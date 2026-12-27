<script setup lang="ts">
import { computed, inject, nextTick, onMounted, onUnmounted, reactive, ref, watch, watchEffect } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, ArrowUp, Bot, Check, LogOut, SkipForward, User } from 'lucide-vue-next'
import { ApiError, errorMessage, request } from '../../api'
import { interviewNavigationKey } from '../../navigation'
import type { Material } from '../../types'
import Notice from '../../components/common/Notice.vue'
import SpeechInput from '../../components/interview/SpeechInput.vue'
import ProjectEvidenceMatrix from '../../components/material/ProjectEvidenceMatrix.vue'
import ConfigurationFields from '../../components/interview/InterviewConfigurationFields.vue'
import SourceCodeEvidence from '../../components/interview/SourceCodeEvidence.vue'
import ReportReview from '../../components/interview/InterviewReport.vue'
import KnowledgeSources from '../../components/interview/KnowledgeSources.vue'
import PrismCrystal from '../../components/prism/PrismCrystal.vue'
import { displayDate, getSession, levelLabels, mutateSession, requestId, sessionTypeLabels, statusLabels } from '../../api/interviews'
import type { InterviewConfig, InterviewSession, MutationBody, ReviewFinding, SessionAction } from '../../models/interview'

const route = useRoute(), id = String(route.params.id)
const navigationContext = inject(interviewNavigationKey, null)
const session = ref<InterviewSession | null>(null), materials = ref<Material[]>([])
const state = reactive({ loading: true, error: '', pollError: '', busy: '' as SessionAction | '', sendingAnswer: false })
const correction = ref(''), editConfiguration = ref(false), clearJd = ref(false), answer = ref(''), openingProject = ref('')
const config = ref<InterviewConfig>({ role: '', level: '', resumeId: '', jdId: '', jd: '', durationMinutes: 10 })
const now = ref(Date.now()), answerStarted = ref(0), messagesPanel = ref<HTMLElement | null>(null)
const timingReceivedAt = ref(Date.now())
const speech = ref<InstanceType<typeof SpeechInput> | null>(null)
const sessionType = computed(() => session.value?.sessionType || 'COMPREHENSIVE')
const quick = computed(() => sessionType.value === 'QUICK')
const isProject = computed(() => sessionType.value === 'PROJECT')
const isSingle = computed(() => sessionType.value === 'SINGLE')
const autoStarted = computed(() => quick.value || isProject.value || isSingle.value)
const enhanced = computed(() => !autoStarted.value && session.value?.experienceVersion === 1)
const showProjectMatrix = computed(() => (enhanced.value || isProject.value) && !!session.value?.report?.matrix && session.value.report.version !== 2)
const backTarget = computed(() => {
  if (quick.value) return { to: '/configure/quick', label: '快速练习' }
  if (isProject.value) return { to: '/configure/project', label: '项目深挖' }
  if (isSingle.value) return { to: '/configure/resume', label: '押题单题' }
  return { to: '/interviews', label: '综合面试与记录' }
})
const modeDisplay = computed(() => {
  if (quick.value) return '快速练习'
  if (isProject.value) return '项目深挖'
  if (isSingle.value) return '押题单题'
  if (enhanced.value) return session.value?.interviewMode === 'TIMED' ? `${session.value.timeLimitMinutes} 分钟计时实战` : '不限时训练'
  return `${session.value?.durationMinutes} 分钟目标`
})
const remainingMs = computed(() => {
  const timing = session.value?.timing
  if (!timing?.enabled) return 0
  const passed = Math.max(0, now.value - timingReceivedAt.value)
  const waiting = Math.max(0, (timing.waitingUntil || 0) - timing.serverNow)
  const charged = timing.running ? passed : waiting > 0 ? Math.max(0, passed - waiting) : 0
  return Math.max(0, timing.remainingMs - charged)
})
const expired = computed(() => enhanced.value && !!session.value?.timing?.enabled && (session.value.timing.expired || remainingMs.value <= 0))
const clockLabel = computed(() => {
  const seconds = Math.ceil(remainingMs.value / 1000)
  return `${String(Math.floor(seconds / 60)).padStart(2, '0')}:${String(seconds % 60).padStart(2, '0')}`
})
const stageStatus = { NOT_STARTED: '未进行', IN_PROGRESS: '进行中', COMPLETED: '已完成', SKIPPED: '已跳过' }
const messages = computed(() => session.value?.messages || [])
const sources = computed(() => session.value?.sources || [])
const warningRecords = computed(() => {
  const records = new Map<string, number>()
  for (const warning of session.value?.warnings || []) {
    const message = warning.replaceAll('来源未获取', '本次未获取到参考文档').replaceAll('重新获取失败，使用此前有效缓存', '已使用本地缓存')
    records.set(message, (records.get(message) || 0) + 1)
  }
  return [...records].map(([message, count]) => ({ message, count }))
})
const currentQuestion = computed(() => [...messages.value].reverse().find(message => message.role === 'ASSISTANT' && message.kind !== 'REPLY'))
const hasStarted = computed(() => messages.value.some(message => message.role === 'ASSISTANT'))
const isLiveRoom = computed(() => hasStarted.value && !session.value?.report)
const speechListening = ref(false)
const crystalEnergy = ref(0)
const thinking = computed(() => state.sendingAnswer || session.value?.status === 'ANSWERING')
const crystalGlow = computed(() =>
  thinking.value
    ? [0.22, 0.34, 0.24, 0.48, 0.3]
    : speechListening.value
      ? [0.42, 0.26, 0.32, 0.36, 0.24]
      : [0.08, 0.08, 0.08, 0.14, 0.08],
)
const roleInitial = computed(() => {
  const clean = (session.value?.role || '面').trim()
  return clean ? clean.slice(0, 1).toUpperCase() : '面'
})
const clockParts = computed(() => {
  const [mm = '00', ss = '00'] = clockLabel.value.split(':')
  return { mm, ss }
})
const waitingSeconds = computed(() => Math.max(0, Math.floor((now.value - answerStarted.value) / 1000)))
const beforeStart = computed(() => !!session.value && !hasStarted.value)
const editable = computed(() => !autoStarted.value && beforeStart.value && ['READY', 'FAILED', 'INTERRUPTED'].includes(session.value?.status || ''))
const preparing = computed(() => !!session.value && !['READY', 'IN_PROGRESS', 'ANSWERING', 'REPORTING', 'REPORT_READY', 'COMPLETED', 'FAILED', 'INTERRUPTED', 'CANCELLED'].includes(session.value.status))
const reviewRunning = computed(() => session.value?.status === 'REPORTING')
const working = computed(() => preparing.value || thinking.value || reviewRunning.value)
const canAnswer = computed(() => session.value?.status === 'IN_PROGRESS' && !!currentQuestion.value?.questionId && !!answer.value.trim() && !state.busy)
const canSkip = computed(() => session.value?.status === 'INTERRUPTED' && session.value.allowedActions?.includes('next') === true)
const canSkipStage = computed(() => enhanced.value && !expired.value && session.value?.allowedActions?.includes('skip-stage') === true)
const nextStage = computed(() => {
  const stages = session.value?.stages || []
  const index = stages.findIndex(stage => stage.id === session.value?.stage)
  return index >= 0 ? stages[index + 1] : undefined
})
const canFinish = computed(() => hasStarted.value && (session.value?.allowedActions ? session.value.allowedActions.includes('finish') : ['IN_PROGRESS', 'COMPLETED'].includes(session.value?.status || '')))
const canRetry = computed(() => session.value?.allowedActions ? session.value.allowedActions.includes('retry') : ['FAILED', 'INTERRUPTED'].includes(session.value?.status || ''))
const summarySections = computed(() => [
  { title: '识别到的技术栈', items: session.value?.summary?.technicalStack || [] },
  { title: '个人核心职责', items: session.value?.summary?.responsibilities || [] },
  { title: '待澄清点', items: session.value?.summary?.clarifications || [] },
  { title: '本场考查方向', items: session.value?.summary?.focus || [] },
])
const stageIndex = computed(() => {
  const phase = session.value?.phase.toUpperCase() || ''
  if (/PLAN|QUESTION|准备问题/.test(phase)) return 3
  if (/RETRIEV|KNOWLEDGE|FETCH|获取|检索/.test(phase)) return 2
  if (/ANAL|RESUME|分析/.test(phase)) return 1
  return 0
})
const stageLabel = computed(() => {
  if (reviewRunning.value) return '核对问答与来源，生成逐题复盘'
  if (quick.value) return '正在准备岗位技术与工程场景问题'
  if (isProject.value) return '正在围绕项目资料准备深挖问题'
  if (isSingle.value) return '正在准备押题单题模拟'
  return ['排队等待', '分析简历与岗位', '检索相关知识', '准备本场题目'][stageIndex.value]
})
const callCount = computed(() => session.value?.usage?.calls ?? session.value?.usage?.attempts)
const hasTokenUsage = computed(() => typeof session.value?.usage?.promptTokens === 'number' || typeof session.value?.usage?.completionTokens === 'number')
const tokenCount = (value: number | undefined) => typeof value === 'number' ? value.toLocaleString('zh-CN') : '未返回'

let disposed = false, polling = false, pollTimer: ReturnType<typeof setTimeout> | undefined, clockTimer: ReturnType<typeof setInterval> | undefined, energyRaf = 0

watchEffect(() => {
  if (typeof document !== 'undefined') {
    document.documentElement.dataset.theme = isLiveRoom.value ? 'room' : 'day'
  }
})

watch([thinking, speechListening, isLiveRoom], ([isThinking, isListening, live]) => {
  if (energyRaf) { cancelAnimationFrame(energyRaf); energyRaf = 0 }
  const active = live && (isThinking || isListening)
  if (!active) { crystalEnergy.value = 0; return }
  const reduced = typeof window !== 'undefined' && typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches
  if (reduced) { crystalEnergy.value = 0.62; return }
  const loop = (t: number) => {
    const s = t / 1000
    const wave = Math.abs(Math.sin(s * 3.1) * 0.65 + Math.sin(s * 6.7) * 0.35)
    crystalEnergy.value = 0.55 + wave * 0.3
    energyRaf = requestAnimationFrame(loop)
  }
  energyRaf = requestAnimationFrame(loop)
})
const pendingKey = `interview-v3:pending:${id}`, draftKey = `interview-v3:draft:${id}`
let pending: { action: SessionAction; fingerprint: string; body: MutationBody } | null = null
let draftQuestion = ''
let speechWrites = Promise.resolve()

function speechWaiting(waiting: boolean) {
  const value = session.value
  if (disposed || !enhanced.value || !value?.timing?.enabled || value.status !== 'IN_PROGRESS' || expired.value) return
  const questionId = currentQuestion.value?.questionId
  speechWrites = speechWrites.then(async () => {
    if (disposed || session.value?.status !== 'IN_PROGRESS' || currentQuestion.value?.questionId !== questionId) return
    const action = waiting ? 'transcription-wait' : 'transcription-resume'
    try {
      setSession(await mutateSession(id, action, { requestId: requestId(), expectedRevision: session.value.revision, expectedQuestionId: questionId }))
    } catch {
      // 通知失败后先恢复服务端版本，文字始终保留；时钟按服务端有界等待恢复。
      try { setSession(await getSession(id)) } catch { state.pollError = '暂未同步语音等待状态，文字已保留；请检查连接。' }
    }
  })
}

function store(key: string, value: unknown) {
  try { if (value === null) sessionStorage.removeItem(key); else sessionStorage.setItem(key, JSON.stringify(value)) } catch { /* 存储不可用时仍保留当前页面草稿，服务端已提交记录不受影响。 */ }
}

function setSession(value: InterviewSession) {
  if (disposed || (session.value && value.revision < session.value.revision)) return
  if (session.value?.timing && value.timing && value.revision === session.value.revision && value.timing.serverNow < session.value.timing.serverNow) return
  timingReceivedAt.value = Date.now(); now.value = Date.now()
  session.value = value
  if (navigationContext) navigationContext.value = { id: value.id, sessionType: value.sessionType || 'COMPREHENSIVE' }
  if (value.status === 'ANSWERING' && !answerStarted.value) answerStarted.value = Date.now()
  if (value.status !== 'ANSWERING' && !state.sendingAnswer) answerStarted.value = 0
  const activeQuestion = [...(value.messages || [])].reverse().find(message => message.role === 'ASSISTANT' && message.kind !== 'REPLY')
  if (draftQuestion && activeQuestion?.questionId && activeQuestion.questionId !== draftQuestion) { answer.value = ''; draftQuestion = ''; store(draftKey, null) }
  if (!config.value.role) config.value = { role: value.role, level: value.level, resumeId: value.resumeId || '', jdId: value.jdId || '', jd: '', durationMinutes: value.durationMinutes || 10, interviewMode: value.interviewMode || 'TRAINING', timeLimitMinutes: value.timeLimitMinutes || 30, projectId: value.projectId || '', projectBrief: value.mainProject?.hypothetical ? '' : value.mainProject?.brief || '' }
}

function schedulePoll(delay?: number) {
  clearTimeout(pollTimer)
  const timedAnswer = session.value?.status === 'IN_PROGRESS' && session.value.timing?.enabled
  if (disposed || !session.value || (!working.value && !state.sendingAnswer && !timedAnswer)) return
  pollTimer = setTimeout(() => void load(), delay ?? (thinking.value ? 250 : timedAnswer ? 5000 : 1000))
}

async function load() {
  if (disposed || polling) return
  polling = true
  try { setSession(await getSession(id)); state.pollError = '' }
  catch (error) { if (!disposed) state.pollError = errorMessage(error) }
  finally { polling = false; state.loading = false; schedulePoll() }
}

function intent(action: SessionAction, extra: Record<string, unknown>) {
  const fingerprint = JSON.stringify({ action, extra })
  if (!pending || pending.action !== action || pending.fingerprint !== fingerprint) {
    pending = { action, fingerprint, body: { requestId: requestId(), expectedRevision: session.value!.revision, ...extra } }
    store(pendingKey, pending)
  }
  return pending.body
}

async function mutate(action: SessionAction, extra: Record<string, unknown> = {}) {
  if (!session.value || state.busy) return
  speech.value?.cancel()
  state.busy = action; state.error = ''
  await speechWrites
  if (disposed) return
  const body = intent(action, extra)
  try {
    let result: InterviewSession
    try { result = await mutateSession(id, action, body) }
    catch (error) {
      if (action !== 'skip-stage' || !(error instanceof ApiError) || error.status !== 409) throw error
      const latest = await getSession(id)
      setSession(latest)
      // 追问和用量可能刚更新版本；只重试原阶段一次，绝不顺带跳过新阶段。
      if (session.value?.stage !== extra.expectedStage || !session.value?.allowedActions?.includes('skip-stage')) throw error
      pending = null; store(pendingKey, null)
      result = await mutateSession(id, action, intent(action, extra))
    }
    setSession(result)
    pending = null; store(pendingKey, null)
    if (action === 'answers' || action === 'skip-stage') { answer.value = ''; draftQuestion = ''; store(draftKey, null) }
    if (action === 'corrections') { correction.value = ''; editConfiguration.value = false; clearJd.value = false }
  } catch (error) {
    state.error = errorMessage(error)
    if (error instanceof ApiError && error.status === 409) {
      pending = null; store(pendingKey, null)
      try { setSession(await getSession(id)); state.pollError = '' }
      catch (refreshError) { state.pollError = errorMessage(refreshError) }
    } else void load()
  } finally {
    state.busy = ''; state.sendingAnswer = false
    if (session.value?.status !== 'ANSWERING') answerStarted.value = 0
    schedulePoll()
  }
}

function submitAnswer() {
  if (!canAnswer.value) return
  state.sendingAnswer = true; answerStarted.value = Date.now(); now.value = Date.now()
  draftQuestion = currentQuestion.value!.questionId!
  schedulePoll(250)
  void mutate('answers', { expectedQuestionId: currentQuestion.value!.questionId, content: answer.value.trim() })
}

function confirm() {
  void mutate('confirm', enhanced.value && openingProject.value.trim() ? { projectBrief: openingProject.value.trim() } : {})
}

function skipStage() {
  if (!canSkipStage.value || state.busy) return
  const current = session.value?.stages?.find(stage => stage.id === session.value?.stage)?.label || '当前阶段'
  const target = nextStage.value ? `进入“${nextStage.value.label}”` : '结束本场问答'
  if (!window.confirm(`跳过“${current}”，${target}？已提交回答会保留，未提交草稿不会提交。`)) return
  void mutate('skip-stage', { expectedStage: session.value!.stage })
}

function correct() {
  if ((!correction.value.trim() && !editConfiguration.value) || !editable.value || state.busy) return
  const extra: Record<string, unknown> = { correction: correction.value.trim() || '已调整本场岗位或资料，请按新配置重新准备。' }
  if (editConfiguration.value) {
    extra.role = config.value.role; extra.level = config.value.level
    extra.resumeId = config.value.resumeId; extra.jdId = config.value.jdId
    if (enhanced.value) { extra.projectId = config.value.projectId || ''; extra.projectBrief = config.value.projectBrief || '' }
    if (config.value.jd.trim() || clearJd.value || (session.value?.jdId && !config.value.jdId)) extra.jd = clearJd.value ? '' : config.value.jd.trim()
  }
  void mutate('corrections', extra)
}

function sourceIds(finding: ReviewFinding) { return (finding.sourceIds || []).filter(sourceId => sources.value.some(source => source.id === sourceId)) }
function findingStatus(finding: ReviewFinding) {
  const status = finding.status.toUpperCase()
  if (['FACT_ERROR', 'INCORRECT', 'ERROR', 'CORRECT', 'SUPPORTED', 'VERIFIED'].includes(status) && !sourceIds(finding).length) return '待核实 · 依据不足'
  return ({ FACT_ERROR: '技术事实有误', INCORRECT: '技术事实有误', ERROR: '技术事实有误', CORRECT: '有依据支持', SUPPORTED: '有依据支持', VERIFIED: '已核实', ANSWER_GAP: '回答有待补充', GAP: '回答有待补充', INCOMPLETE: '回答有待补充', INSUFFICIENT: '待核实 · 依据不足', CONFLICT: '来源存在冲突', CONFLICTING: '来源存在冲突', UNCERTAIN: '待核实' } as Record<string, string>)[status] || '待核实'
}

watch(answer, value => {
  if (value) { draftQuestion = currentQuestion.value?.questionId || draftQuestion; store(draftKey, { questionId: draftQuestion, content: value }) }
  else store(draftKey, null)
})
watch(expired, value => { if (value) speech.value?.stopAndKeepDraft() }, { flush: 'sync' })
watch(() => messages.value.length, async () => {
  await nextTick()
  // 新问题与输入框同时就绪，避免平滑滚动期间仍停留在旧问题。
  if (messagesPanel.value) {
    messagesPanel.value.scrollTop = messagesPanel.value.scrollHeight
    // 手机还存在页面滚动，输入框失焦后也应看得到刚收到的问题。
    const questions = messagesPanel.value.querySelectorAll<HTMLElement>('.message:not(.user) .message-content')
    questions[questions.length - 1]?.scrollIntoView?.({ block: 'nearest', behavior: 'instant' })
  }
})

onMounted(async () => {
  try {
    const rawPending = sessionStorage.getItem(pendingKey)
    if (rawPending) { const value = JSON.parse(rawPending); if (value?.body?.requestId && typeof value.fingerprint === 'string') pending = value }
    const rawDraft = sessionStorage.getItem(draftKey)
    if (rawDraft) { const value = JSON.parse(rawDraft); if (typeof value.content === 'string') { answer.value = value.content; draftQuestion = value.questionId || '' } }
  } catch { /* 损坏的本地草稿不影响读取服务端已保存的会话。 */ }
  clockTimer = setInterval(() => { if (thinking.value || session.value?.timing?.enabled) now.value = Date.now() }, 250)
  await load()
  if (!autoStarted.value) void request<Material[]>('/materials').then(value => { if (!disposed) materials.value = value }).catch(() => {})
})
onUnmounted(() => {
  disposed = true
  clearTimeout(pollTimer)
  clearInterval(clockTimer)
  if (energyRaf) { cancelAnimationFrame(energyRaf); energyRaf = 0 }
  if (typeof document !== 'undefined') document.documentElement.dataset.theme = 'day'
  if (navigationContext?.value?.id === id) navigationContext.value = null
})
</script>

<template>
  <div class="page interview-page interview-session-page" :class="{ 'is-room-page': isLiveRoom }">
    <!-- 非实时面试间状态（准备中、摘要确认、纠偏、复盘）：保持日光玻璃顶栏 -->
    <header v-if="!isLiveRoom" class="page-heading">
      <nav class="interview-actions" :aria-label="`${backTarget.label}导航`">
        <RouterLink :to="backTarget.to" class="text-link">← {{ backTarget.label }}</RouterLink>
        <RouterLink to="/" class="text-link">返回练习概览</RouterLink>
      </nav>
      <h1>{{ session?.role || '综合面试' }}</h1>
      <p v-if="session">{{ levelLabels[session.level] || session.level }} · {{ modeDisplay }}<span v-if="isSingle"> · 单题深度追问</span><span v-else-if="session.plannedQuestionCount"> · {{ autoStarted ? '' : '计划 ' }}{{ session.plannedQuestionCount }} 道主问题{{ autoStarted ? '，追问另计' : '，实际轮数灵活调整' }}</span> · {{ displayDate(session.createdAt) }}</p>
    </header>

    <div v-if="state.error || state.pollError" class="session-alerts">
      <Notice :message="state.error" kind="error" />
      <Notice :message="state.pollError" kind="warning" />
      <div class="interview-actions">
        <button class="btn btn-glass btn-secondary btn-sm" :disabled="state.busy !== ''" data-action="reload" @click="load">刷新已保存状态</button>
      </div>
    </div>

    <p v-if="state.loading" role="status" class="plate loading-banner muted">正在恢复本场面试…</p>

    <template v-if="session">
      <SourceCodeEvidence v-if="!hasStarted" :source="session.sourceCode" />

      <div v-if="!isLiveRoom" class="interview-meta">
        <span class="badge">{{ statusLabels[session.status] || '任务处理中' }}</span>
        <span v-if="session.mock" class="badge badge-orange">Mock 测试 · 非真实模型评估</span>
        <span class="tiny muted">离开或刷新后可继续查看</span>
      </div>

      <section v-if="session.status === 'FAILED' || session.status === 'INTERRUPTED'" class="plate interview-recovery" aria-labelledby="interview-recovery-title">
        <Notice v-if="session.error" :message="session.error" kind="error" />
        <h2 id="interview-recovery-title">已保留输入与已提交的回答</h2>
        <p class="form-help">恢复由你明确发起，不会自动重复调用模型。重试会计入本场调用上限。</p>
        <div class="interview-actions">
          <button v-if="canRetry" class="btn btn-ink btn-primary btn-sm" :disabled="!!state.busy" data-action="retry" @click="mutate('retry')">{{ state.busy === 'retry' ? '正在恢复…' : '重试本次任务' }}</button>
          <button v-if="session.allowedActions?.includes('continue-without-source')" class="btn btn-glass btn-secondary btn-sm" :disabled="!!state.busy" @click="mutate('continue-without-source')">仅使用项目资料继续</button>
          <button v-if="canSkip" class="btn btn-glass btn-secondary btn-sm" :disabled="!!state.busy" data-action="next" @click="mutate('next')">跳至下一道准备问题</button>
          <button class="btn btn-ghost btn-sm" :disabled="!!state.busy" @click="load">刷新已保存状态</button>
        </div>
      </section>
      <Notice v-else-if="session.error" :message="session.error" kind="error" />

      <details v-if="warningRecords.length" class="interview-session-notices">
        <summary>
          <span>本场提示记录</span>
          <span class="interview-notice-count">{{ warningRecords.length }} 项提示 · {{ session.warnings?.length }} 条记录</span>
        </summary>
        <ul>
          <li v-for="warning in warningRecords" :key="warning.message">
            <span class="interview-notice-text">{{ warning.message }}</span>
            <span v-if="warning.count > 1" class="interview-notice-count">记录 {{ warning.count }} 次</span>
          </li>
        </ul>
      </details>

      <p v-if="!autoStarted && !isLiveRoom && !session.resumeId && session.report?.version !== 2" class="interview-note">本场未选择简历，不会推断你没有提供的项目经历。</p>

      <!-- 非实时态（如已出旧版复盘）仍展示阶段进度 -->
      <section v-if="!isLiveRoom && enhanced && hasStarted && session.report?.version !== 2" class="plate interview-round-progress" aria-label="本场面试进度">
        <div class="heading-row">
          <h2>本场进度</h2>
          <span v-if="session.timing?.enabled" class="interview-clock num" data-interview-clock :class="{ urgent: remainingMs < 180000 }">剩余 {{ clockLabel }}</span>
          <span v-else class="badge">不限时训练</span>
        </div>
        <ol v-if="session.stages?.length" class="interview-rounds" aria-label="面试四阶段">
          <li v-for="item in session.stages" :key="item.id" :aria-current="session.stage === item.id && item.status === 'IN_PROGRESS' ? 'step' : undefined" :class="{ active: item.status === 'IN_PROGRESS', complete: item.status === 'COMPLETED' }">
            <strong>{{ item.label }}</strong>
            <span>{{ stageStatus[item.status] }}</span>
          </li>
        </ol>
        <p v-if="session.report && session.stages?.some(item => item.status !== 'COMPLETED')" class="form-help">本场存在未完成阶段，仅表示本场未完成对应流程，不算答错。</p>
      </section>

      <!-- 准备中 / 复盘生成中（日光玻璃步骤卡） -->
      <section v-if="preparing || reviewRunning" class="plate interview-preparation" aria-labelledby="interview-progress-title" aria-live="polite" :data-phase="session.phase">
        <div class="heading-row">
          <h2 id="interview-progress-title">{{ reviewRunning ? '正在查证复盘' : autoStarted ? '正在准备本场问题' : '正在为你深度准备' }}</h2>
          <span class="spinner" aria-hidden="true"></span>
        </div>
        <p role="status">{{ stageLabel }}</p>
        <p class="tiny muted">{{ session.phase }}</p>
        <ol v-if="preparing && !autoStarted" class="interview-steps" aria-label="准备阶段">
          <li v-for="(label, index) in ['排队', '分析简历与岗位', '检索知识', '准备题目']" :key="label" :aria-current="index === stageIndex ? 'step' : undefined" :class="{ active: index === stageIndex, passed: index < stageIndex }">
            <span class="step-index num">{{ index + 1 }}</span>{{ label }}
          </li>
        </ol>
        <p class="tiny muted">{{ reviewRunning ? '通常约 3 分钟。逐题核实依据，缺失或冲突会明确标记。' : isProject ? '将围绕项目资料与源码证据自动开考，完成后可在复盘查看 7 维项目证据矩阵。' : isSingle ? '单题模拟就绪后直接进入追问与复盘。' : quick ? '题目准备好后直接开始。可以离开页面，稍后从统一历史继续。' : '通常需要 1～3 分钟。任务在后台执行，可以先离开，回来后从记录继续。' }}</p>
        <div class="interview-actions">
          <RouterLink to="/history" class="btn btn-glass btn-secondary btn-sm">返回记录，稍后再看</RouterLink>
          <button class="btn btn-ghost btn-sm" :disabled="!!state.busy" @click="mutate('cancel')">取消本场任务</button>
        </div>
      </section>

      <!-- 开考前摘要确认卡（日光玻璃） -->
      <section v-if="session.summary && Object.keys(session.summary).length > 0 && editable" class="plate interview-summary" aria-labelledby="interview-summary-title">
        <div class="heading-row">
          <h2 id="interview-summary-title">开考前，确认我们理解了你。</h2>
          <span class="badge">仅用于本场</span>
        </div>
        <p class="muted">重点确认个人职责与待澄清点；这里不会提前展示面试题和参考答案。</p>
        <div v-if="enhanced && session.mainProject" class="interview-main-project">
          <h3>本场主项目：{{ session.mainProject.name }}</h3>
          <p>{{ session.mainProject.brief || '尚未提供真实项目，可在下方补充后重新准备。' }}</p>
          <p v-if="session.mainProject.hypothetical" class="form-help">本场暂用假设场景；没有真实项目时不生成经历证据矩阵。</p>
        </div>
        <div v-if="enhanced && session.mainProject?.hypothetical" class="form-field">
          <label for="interview-opening-project">开场前简述一个真实项目 <span class="muted">（可选）</span></label>
          <textarea id="interview-opening-project" v-model="openingProject" maxlength="5000" :disabled="!!state.busy" placeholder="例如：我参与订单系统，负责支付回调与幂等处理。"></textarea>
          <p class="form-help">随确认开考保存，面试从澄清你的实际职责开始；留空则继续假设场景。</p>
        </div>
        <div class="interview-summary-grid">
          <section v-for="part in summarySections" :key="part.title">
            <h3>{{ part.title }}</h3>
            <ul v-if="part.items.length" class="reading-list">
              <li v-for="(item, index) in part.items" :key="index">{{ item }}</li>
            </ul>
            <p v-else class="tiny muted">暂无明确内容，面试中进一步澄清。</p>
          </section>
        </div>
        <div v-if="session.status === 'READY'" class="interview-actions">
          <button class="btn btn-ink btn-primary" :disabled="!!state.busy" data-action="confirm" @click="confirm">{{ state.busy === 'confirm' ? '正在开考…' : '确认无误，直接开始' }}</button>
          <button class="btn btn-glass btn-secondary" :disabled="!!state.busy" data-action="refresh" @click="mutate('refresh')">刷新知识并重新准备</button>
        </div>
      </section>

      <!-- 纠正本场理解（日光玻璃） -->
      <section v-if="editable" class="plate interview-correction" aria-labelledby="interview-correction-title">
        <h2 id="interview-correction-title">纠正本场理解</h2>
        <p class="form-help">例如：“架构由同事设计，我负责接入和故障处理”。更正会重新准备，只影响本场，不修改原简历。</p>
        <label for="interview-correction">需要纠正或补充的事实</label>
        <textarea id="interview-correction" v-model="correction" maxlength="5000" :disabled="!!state.busy" placeholder="指出职责、业务背景或技能理解中的偏差。"></textarea>
        <label class="interview-check">
          <input v-model="editConfiguration" type="checkbox" :disabled="!!state.busy" />
          同时更换本场岗位、简历或 JD<span v-if="enhanced">、主项目</span>
        </label>
        <template v-if="editConfiguration">
          <ConfigurationFields v-model="config" :materials="materials" :disabled="!!state.busy" :legacy="!enhanced" correction />
          <label class="interview-check">
            <input v-model="clearJd" type="checkbox" :disabled="!!state.busy" />
            清除本场补充 JD
          </label>
        </template>
        <button class="btn btn-glass btn-secondary" data-action="correct" :disabled="!!state.busy || (!correction.trim() && !editConfiguration) || (editConfiguration && (!config.role || !config.level))" @click="correct">{{ state.busy === 'corrections' ? '正在保存更正…' : '保存更正，重新准备' }}</button>
      </section>

      <ReportReview v-if="session.report?.version === 2" :session="session" />

      <!-- 工作台主体：实时作答为「棱面」暗色玻璃面试间 -->
      <div class="interview-workspace" :class="{ 'is-live room': isLiveRoom }">
        <!-- 暗色玻璃面试间顶栏 -->
        <header v-if="isLiveRoom" class="room-top">
          <div class="room-who">
            <RouterLink :to="backTarget.to" class="room-back" :aria-label="`返回${backTarget.label}`" :title="`返回${backTarget.label}`">
              <ArrowLeft :size="16" aria-hidden="true" />
            </RouterLink>
            <i class="mark mark-dark" aria-hidden="true">{{ roleInitial }}</i>
            <div class="room-who-text">
              <div class="room-who-title">
                <h1>{{ session.role }}</h1>
                <span class="room-status-pill">{{ statusLabels[session.status] || '进行中' }}</span>
                <span v-if="session.mock" class="badge badge-orange">Mock 测试</span>
              </div>
              <small>
                {{ levelLabels[session.level] || session.level }} · {{ modeDisplay }}<template v-if="isSingle"> · 单题深度追问</template><template v-else-if="session.plannedQuestionCount"> · {{ autoStarted ? '' : '计划 ' }}{{ session.plannedQuestionCount }} 道主问题{{ autoStarted ? '，追问另计' : '' }}</template> · {{ displayDate(session.createdAt) }}
              </small>
            </div>
          </div>

          <section v-if="enhanced && (session.stages?.length || canSkipStage)" class="room-center" aria-label="本场面试进度">
            <ol v-if="session.stages?.length" class="room-steps" aria-label="面试四阶段">
              <li
                v-for="item in session.stages"
                :key="item.id"
                :data-state="item.status === 'IN_PROGRESS' ? 'now' : item.status === 'COMPLETED' ? 'past' : item.status === 'SKIPPED' ? 'skipped' : 'next'"
                :aria-current="session.stage === item.id && item.status === 'IN_PROGRESS' ? 'step' : undefined"
              >
                <i class="step-orb" aria-hidden="true">
                  <Check v-if="item.status === 'COMPLETED'" :size="9" stroke-width="3" />
                </i>
                <span class="step-label">{{ item.label }}</span>
                <span class="sr-only">{{ stageStatus[item.status] }}</span>
              </li>
            </ol>
            <button
              v-if="canSkipStage"
              class="btn btn-room btn-sm skip-stage-btn"
              :disabled="!!state.busy"
              data-action="skip-stage"
              :title="nextStage ? `进入${nextStage.label}，已有回答保留` : '结束本场问答'"
              @click="skipStage"
            >
              <SkipForward :size="14" aria-hidden="true" />
              <span>{{ state.busy === 'skip-stage' ? '正在跳过…' : nextStage ? '跳过当前阶段' : '跳过反问，结束面试' }}</span>
            </button>
          </section>
          <div v-else class="room-center-spacer" aria-hidden="true" />

          <div class="room-right">
            <time
              v-if="session.timing?.enabled"
              class="num room-clock"
              data-interview-clock
              :data-low="remainingMs < 180000"
              :aria-label="`剩余 ${clockLabel}`"
            >
              {{ clockParts.mm }}<i>:</i>{{ clockParts.ss }}
            </time>
            <span v-else class="room-mode-pill">不限时训练</span>
            <button
              v-if="canFinish"
              class="btn btn-room btn-sm finish-btn"
              :disabled="!!state.busy"
              data-action="finish"
              @click="mutate('finish')"
            >
              <LogOut :size="15" aria-hidden="true" />
              <span>{{ state.busy === 'finish' ? '正在创建复盘任务…' : session.status === 'COMPLETED' ? '生成查证复盘' : '结束面试，查证复盘' }}</span>
            </button>
          </div>
        </header>

        <!-- 到点提示（暗色面试间内清晰醒目） -->
        <div v-if="isLiveRoom && enhanced && expired && session.status === 'IN_PROGRESS'" class="room-expired-banner" role="status">
          时间已到，已停止新题与语音输入。草稿已保留，请校对最后一答后手动提交；也可直接结束面试。
        </div>

        <div class="workspace-columns" :class="{ 'room-body': isLiveRoom }">
          <!-- 左栏：核心对话与作答舱 -->
          <section v-if="hasStarted && session.report?.version !== 2" class="chat-panel interview-dialogue" :class="isLiveRoom ? 'room-stage' : 'plate'" aria-labelledby="interview-dialogue-title">
            <header class="chat-header">
              <div class="chat-header-left">
                <i v-if="isLiveRoom" class="live-dot" :class="{ 'is-thinking': thinking, 'is-listening': speechListening }" aria-hidden="true" />
                <h2 id="interview-dialogue-title">{{ session.report ? '本场原始问答' : quick ? '围绕技术，讲清思路' : isProject ? '围绕项目，逐层深挖' : isSingle ? '围绕押题，深度作答' : '围绕经历，逐层深入' }}</h2>
              </div>
              <span class="tiny muted">每道主问题最多追问两次</span>
            </header>

            <div ref="messagesPanel" class="chat-messages interview-messages" role="log" aria-label="面试对话" aria-live="polite">
              <article v-for="message in messages" :key="message.id" class="message" :class="{ user: message.role === 'USER', assistant: message.role === 'ASSISTANT' }">
                <span class="avatar" aria-hidden="true">
                  <User v-if="message.role === 'USER'" :size="16" />
                  <Bot v-else :size="17" />
                </span>
                <div class="message-body">
                  <p class="message-meta">
                    <span>{{ message.role === 'USER' ? '你的回答' : message.kind === 'REPLY' ? '面试官回应' : '面试官' }}</span>
                    <span v-if="message.fallback" class="badge badge-orange">切换为已准备的相关备用问题</span>
                  </p>
                  <div class="message-content">{{ message.content }}</div>
                  <p v-if="message.hasCodeEvidence" class="tiny muted message-evidence-note">本题有源码依据 · 复盘中查看</p>
                </div>
              </article>

              <div v-if="thinking" class="interview-thinking" data-thinking role="status" aria-live="polite">
                <span class="avatar thinking-avatar" aria-hidden="true">
                  <Bot :size="16" />
                </span>
                <div class="thinking-body">
                  <div class="thinking-header">
                    <span class="thinking-pulse" aria-hidden="true" />
                    <strong>面试官思考中</strong>
                  </div>
                  <p class="tiny">{{ state.sendingAnswer ? '正在保存并处理本次回答，请勿重复提交。' : '回答已保存，正在针对你的表述组织追问。' }}<span v-if="waitingSeconds"> 已等待 {{ waitingSeconds }} 秒。</span></p>
                  <template v-if="waitingSeconds >= 8 && !state.sendingAnswer">
                    <p class="tiny">仍在生成追问，回答已保存。页面会自动更新，也可刷新查看最新状态。</p>
                    <button class="btn btn-room btn-sm" :disabled="!!state.busy" data-action="reload" @click="load">刷新已保存状态</button>
                  </template>
                </div>
              </div>
            </div>

            <form v-if="['IN_PROGRESS', 'ANSWERING'].includes(session.status) || state.sendingAnswer" class="composer modern-composer" @submit.prevent="submitAnswer">
              <div class="composer-pill-card">
                <label for="interview-answer" class="sr-only">你的回答</label>
                <textarea
                  id="interview-answer"
                  v-model="answer"
                  maxlength="12000"
                  rows="1"
                  :disabled="session.status !== 'IN_PROGRESS' || !!state.busy"
                  placeholder="写下你的思路、实现细节或方案权衡…"
                  @keydown.ctrl.enter.prevent="submitAnswer"
                  @keydown.meta.enter.prevent="submitAnswer"
                ></textarea>
                <div class="composer-action-area">
                  <SpeechInput
                    ref="speech"
                    v-model="answer"
                    variant="apple"
                    :context-key="currentQuestion?.questionId"
                    :max-length="12000"
                    :disabled="session.status !== 'IN_PROGRESS' || !!state.busy || expired"
                    @waiting="speechWaiting"
                    @listening="speechListening = $event"
                  />
                  <button
                    class="composer-send-btn"
                    type="button"
                    data-action="answer"
                    :disabled="!canAnswer"
                    :aria-label="state.sendingAnswer ? '正在提交…' : '发送回答'"
                    :title="canAnswer ? '发送回答 (Ctrl / ⌘ + Enter)' : '请输入回答'"
                    @click="submitAnswer"
                  >
                    <span v-if="state.sendingAnswer" class="spinner composer-spinner" />
                    <ArrowUp v-else :size="18" stroke-width="2.4" />
                  </button>
                </div>
              </div>
              <p class="speech-disclosure">浏览器可能在线处理语音；本工具不保存音频</p>
              <div class="composer-footer">
                <span class="tiny muted">Ctrl / ⌘ + Enter 提交 · Shift + Enter 换行 · 已提交记录自动保存</span>
                <span class="tiny num muted">{{ answer.length }} / 12000</span>
              </div>
            </form>
          </section>

          <div v-if="canFinish && (!hasStarted || session.report)" class="interview-actions interview-finish">
            <button class="btn btn-glass btn-secondary" :disabled="!!state.busy" data-action="finish" @click="mutate('finish')">{{ state.busy === 'finish' ? '正在创建复盘任务…' : session.status === 'COMPLETED' ? '生成查证复盘' : '结束面试，查证复盘' }}</button>
            <span class="tiny muted">只评价实际问过且已回答的内容。</span>
          </div>
          <p v-if="session.status === 'CANCELLED'" class="plate" style="padding: 20px">本场已取消，已保存的输入与问答仍可在这里查看。</p>

          <section v-if="session.report && session.report.version !== 2" class="interview-report" aria-labelledby="interview-report-title">
            <div class="heading-row">
              <h2 id="interview-report-title">有依据的逐题复盘</h2>
              <span class="badge">保留不同合理方案</span>
            </div>
            <p class="plate interview-report-summary">{{ session.report.summary }}</p>
            <article v-for="(finding, index) in session.report.findings || []" :key="`${finding.questionId}-${index}`" class="plate interview-finding">
              <h3>{{ messages.find(message => message.role === 'ASSISTANT' && message.questionId === finding.questionId)?.content || `已答问题 ${index + 1}` }}</h3>
              <span class="badge" data-finding-status>{{ findingStatus(finding) }}</span>
              <p>{{ finding.assessment }}</p>
              <p v-if="finding.sourceQuote && sourceIds(finding).length" class="interview-source-quote" data-source-quote><strong>核对原文：</strong>{{ finding.sourceQuote }}</p>
              <p v-if="finding.suggestion"><strong>改进建议：</strong>{{ finding.suggestion }}</p>
              <div v-if="sourceIds(finding).length" class="interview-actions">
                <span class="tiny muted">具体依据：</span>
                <a v-for="sourceId in sourceIds(finding)" :key="sourceId" :href="`#interview-source-${sourceId}`" class="text-link">{{ sources.find(source => source.id === sourceId)?.title }}</a>
              </div>
              <p v-else class="tiny muted">没有可回查的技术来源时，不作为已核实的技术判错。</p>
            </article>
            <p v-if="!session.report.findings?.length" class="muted">样本不足，未生成逐题能力判断。</p>
          </section>

          <ProjectEvidenceMatrix v-if="showProjectMatrix" :matrix="session.report!.matrix!" source-kind="V3" :source-id="session.id" />

          <!-- 右栏：暗色玻璃仪表舱（WebGL 棱面晶体 + 本场上下文 + 源码/知识依据） -->
          <aside class="interview-inspector" :class="{ desk: isLiveRoom }" aria-label="面试上下文与依据">
            <template v-if="isLiveRoom">
              <div class="crystal-dock">
                <PrismCrystal
                  class="desk-crystal"
                  :dark="true"
                  :energy="crystalEnergy"
                  :beam="thinking ? 0.5 : 1"
                  :glow="crystalGlow"
                  :scores="[78, 78, 78, 78, 78]"
                  :center="[0.5, 0.48]"
                  :scale="0.32"
                  :fallback-size="168"
                />
                <span class="crystal-status" :class="{ 'is-active': thinking || speechListening }">
                  {{ thinking ? '面试官思考中' : speechListening ? '语音听写中' : '专注聆听' }}
                </span>
              </div>

              <div class="inspector-card desk-context-card">
                <div class="inspector-heading">
                  <h2>本场上下文</h2>
                  <span class="tiny muted">只读</span>
                </div>
                <section class="inspector-context">
                  <h3>{{ session.role }}</h3>
                  <p class="form-help">{{ levelLabels[session.level] || session.level }} · {{ sessionTypeLabels[sessionType] || '综合面试' }}</p>
                  <dl class="context-data">
                    <div>
                      <dt>已提交回答</dt>
                      <dd class="num">{{ messages.filter(m => m.role === 'USER').length }}</dd>
                    </div>
                    <div v-if="session.plannedQuestionCount">
                      <dt>计划主问题</dt>
                      <dd class="num">{{ session.plannedQuestionCount }}</dd>
                    </div>
                  </dl>
                  <template v-if="session.mainProject">
                    <h4 class="context-project-title">{{ session.mainProject.name }}</h4>
                    <p class="context-project-brief">{{ session.mainProject.brief }}</p>
                  </template>
                  <p v-if="!autoStarted && !session.resumeId" class="form-help context-note">本场未选择简历，不会推断你没有提供的项目经历。</p>
                  <p v-if="session.timing?.enabled && !expired" class="form-help context-note">阅读、思考和作答计时；模型生成与系统等待不扣时。</p>
                  <p class="form-help context-note">正式作答时不展示参考答案。完成复盘后，可回查回答与技术依据。</p>
                </section>
                <SourceCodeEvidence :source="session.sourceCode" />
              </div>
            </template>

            <KnowledgeSources
              v-if="sources.length || session.agentTopics?.length || session.knowledgeRetrieval?.length"
              :sources="sources"
              :retrieval="session.knowledgeRetrieval"
              :agent-topics="session.agentTopics"
              :planned-question-count="session.plannedQuestionCount"
            />
          </aside>
        </div>
      </div>

      <footer class="footer-note mono" :class="{ 'room-footer': isLiveRoom }">
        <span v-if="callCount !== undefined">本场模型尝试 {{ callCount }}<template v-if="session.usage?.maxCalls"> / {{ session.usage.maxCalls }}</template> 次。</span>
        <span v-if="hasTokenUsage" data-token-usage>已统计 Token：输入 {{ tokenCount(session.usage?.promptTokens) }} · 输出 {{ tokenCount(session.usage?.completionTokens) }} · 合计 {{ tokenCount(session.usage?.totalTokens) }}<template v-if="session.usage?.usageIncomplete">；部分调用未返回用量，统计不完整。</template></span>
        <span v-else data-token-usage>暂未取得 Token 用量。</span>
      </footer>
    </template>
  </div>
</template>

<style scoped>
/* =========================================================
 * 基础与日光玻璃态（准备中 / 摘要确认 / 纠偏 / 恢复 / 复盘）
 * ========================================================= */
.interview-session-page {
  max-width: 1240px;
  padding: 20px 32px 48px;
}
.interview-session-page.is-room-page {
  max-width: none;
  padding: 0;
  min-height: calc(100dvh - 72px);
  display: flex;
  flex-direction: column;
  background: radial-gradient(90% 70% at 24% 18%, #121a21 0%, #0a0e12 62%);
  color: var(--ink);
}
.interview-page .btn { min-height: 36px; }
.interview-page :is(button, a, summary, textarea, input):focus-visible { outline: 2px solid var(--f3); outline-offset: 2px; }
.interview-actions { display: flex; align-items: center; flex-wrap: wrap; gap: 10px 16px; margin: 16px 0; }
.interview-actions .text-link { display: inline-flex; align-items: center; min-height: 32px; }
.interview-page .page-heading .interview-actions { margin: 0 0 12px; }
.session-alerts { padding: 12px 24px 0; }
.is-room-page .session-alerts { padding: 12px 28px 0; }
.loading-banner { padding: 24px; font-size: 14px; }
.interview-meta { display: flex; flex-wrap: wrap; gap: 10px 14px; align-items: center; margin-bottom: 18px; }

.interview-session-notices {
  margin-bottom: 16px;
  padding: 0 16px;
  border-radius: 14px;
  border: 1px solid var(--line);
  background: var(--surface-soft);
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.75;
}
.is-room-page .interview-session-notices {
  margin: 12px 28px 0;
  background: rgba(210, 228, 244, 0.05);
  border-color: rgba(200, 222, 240, 0.11);
}
.interview-session-notices summary {
  min-height: 38px;
  padding-block: 8px;
  cursor: pointer;
  overflow-wrap: anywhere;
}
.interview-session-notices summary:hover { color: var(--ink); }
.interview-session-notices summary > span + span { margin-left: 12px; }
.interview-notice-count { color: var(--ink-3); font-size: 12.5px; font-variant-numeric: tabular-nums; }
.interview-session-notices ul { list-style: none; margin: 0; padding: 0 0 12px; }
.interview-session-notices li { display: flex; flex-wrap: wrap; align-items: baseline; gap: 4px 16px; padding-block: 10px; }
.interview-session-notices li + li { border-top: 1px solid var(--line); }
.interview-notice-text { min-width: 0; overflow-wrap: anywhere; white-space: pre-wrap; }

.interview-recovery {
  margin-bottom: 16px;
  padding: 20px 24px;
}
.is-room-page .interview-recovery { margin: 14px 28px 0; }
.interview-recovery h2 { font-size: 15.5px; line-height: 1.5; color: var(--ink); }
.interview-recovery .form-help { font-size: 13.5px; margin-top: 6px; }
.interview-recovery .interview-actions { margin-bottom: 0; }
.interview-recovery :deep(.notice) { font-size: 13.5px; }

.interview-note { color: var(--ink-3); font-size: 13px; margin-bottom: 18px; }
.interview-preparation,
.interview-summary,
.interview-correction,
.interview-round-progress {
  padding: 24px 26px;
  margin-bottom: 18px;
}
.interview-preparation > p { margin-top: 10px; color: var(--ink-2); }
.interview-steps { padding: 0; list-style: none; display: flex; gap: 12px; margin-block: 22px; flex-wrap: wrap; }
.interview-steps li {
  flex: 1 1 150px;
  min-height: 58px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 14px;
  background: rgba(255, 255, 255, 0.62);
  color: var(--ink-3);
  border: 1px solid var(--line);
  border-radius: 14px;
  font-size: 13.5px;
  font-weight: 500;
}
.interview-steps li.active {
  color: var(--ink);
  border-color: rgba(70, 163, 228, 0.45);
  background: rgba(255, 255, 255, 0.94);
  box-shadow: 0 6px 16px -10px rgba(70, 163, 228, 0.45);
}
.interview-steps li.passed { color: var(--ink-2); }
.step-index {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 12px;
  background: rgba(38, 60, 80, 0.08);
  color: var(--ink);
}
.interview-steps li.active .step-index { background: var(--ink); color: #fff; }

.interview-summary > p { margin-bottom: 16px; }
.interview-summary-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 22px 28px; margin-top: 16px; }
.interview-summary-grid h3 { margin-bottom: 8px; font-size: 13.5px; color: var(--ink); }
.interview-summary-grid section { min-width: 0; }
.interview-main-project {
  margin-block: 18px;
  padding: 16px 18px;
  border-radius: 14px;
  background: rgba(244, 248, 251, 0.78);
  border: 1px solid var(--line);
  border-left: 3px solid var(--f3);
}
.interview-main-project h3 { font-size: 14.5px; color: var(--ink); }
.interview-main-project > p { white-space: pre-wrap; overflow-wrap: anywhere; margin-top: 8px; color: var(--ink-2); }
.interview-clock { font-size: 20px; font-weight: 600; font-variant-numeric: tabular-nums; }
.interview-clock.urgent { color: var(--danger); }
.interview-rounds { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 10px; list-style: none; padding: 0; margin: 14px 0 8px; }
.interview-rounds li {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid var(--line);
  background: rgba(255, 255, 255, 0.56);
  color: var(--ink-3);
}
.interview-rounds li.active { border-color: rgba(70, 163, 228, 0.45); background: var(--accent-soft); color: var(--accent-ink); }
.interview-rounds li.complete { color: var(--ink); }
.interview-rounds strong { font-size: 13.5px; line-height: 1.5; }
.interview-rounds span { font-size: 12px; }

.interview-correction h2 + p { margin: 8px 0 18px; }
.interview-check { display: flex; align-items: center; gap: 10px; min-height: 36px; margin: 14px 0; font-weight: 450; color: var(--ink-2); }
.interview-check input { width: 17px; height: 17px; accent-color: var(--ink); }

.interview-finish { margin-bottom: 24px; }
.interview-report-summary { padding: 18px 22px; margin-bottom: 16px; white-space: pre-wrap; overflow-wrap: anywhere; color: var(--ink); }
.interview-finding { padding: 20px 24px; margin-bottom: 14px; }
.interview-finding h3 { font-size: 16.5px; line-height: 1.65; margin-bottom: 12px; color: var(--ink); }
.interview-finding p { margin-top: 12px; max-width: 80ch; white-space: pre-wrap; overflow-wrap: anywhere; color: var(--ink-2); }
.interview-source-quote { border-left: 2.5px solid var(--f3); padding-left: 14px; color: var(--ink-2); }
.interview-finding .interview-actions { margin-bottom: 0; }

/* 非实时态（如已出旧版复盘）的对话回放面板 */
.interview-dialogue { padding: 0; overflow: hidden; margin-bottom: 18px; }
.interview-dialogue .chat-header { padding: 14px 20px; border-bottom: 1px solid var(--line); display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.interview-dialogue h2 { font-size: 14px; font-weight: 600; color: var(--ink); }
.interview-messages { max-height: 62dvh; min-height: 140px; scroll-behavior: auto; }

/* =========================================================
 * 「棱面」暗色玻璃面试间（实时作答态，高保真复刻 Room.tsx）
 * ========================================================= */
.interview-workspace.is-live.room {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: calc(100dvh - 118px);
  color: var(--ink);
  background: transparent;
}

/* 顶栏 .room-top */
.room-top {
  position: relative;
  z-index: 4;
  display: grid;
  grid-template-columns: minmax(220px, 1fr) auto minmax(220px, 1fr);
  align-items: center;
  gap: 16px;
  padding: 14px 28px;
  border-bottom: 1px solid rgba(200, 222, 240, 0.08);
  background: linear-gradient(180deg, rgba(16, 22, 28, 0.72), rgba(10, 14, 18, 0.35));
  backdrop-filter: blur(18px);
}
.room-who { display: flex; gap: 12px; align-items: center; min-width: 0; }
.room-back {
  width: 34px;
  height: 34px;
  flex: none;
  border-radius: 10px;
  display: grid;
  place-items: center;
  color: var(--ink-2);
  background: rgba(210, 228, 244, 0.06);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.08), 0 0 0 1px rgba(210, 228, 244, 0.08);
  transition: background 0.16s, color 0.16s;
}
.room-back:hover { background: rgba(210, 228, 244, 0.14); color: var(--ink); }
.mark-dark {
  --tint: #24313c;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  font-size: 16px;
}
.room-who-text { min-width: 0; }
.room-who-title { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.room-who-title h1 {
  font-size: 15.5px;
  font-weight: 600;
  line-height: 1.35;
  color: var(--ink);
  letter-spacing: -0.01em;
}
.room-status-pill {
  font-size: 11.5px;
  font-weight: 550;
  padding: 2px 8px;
  border-radius: 99px;
  color: var(--ink-2);
  background: rgba(210, 228, 244, 0.08);
  box-shadow: inset 0 0 0 1px rgba(210, 228, 244, 0.1);
}
.room-who small {
  display: block;
  margin-top: 2px;
  font-size: 12px;
  line-height: 1.45;
  color: var(--ink-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* 中央四阶段发光圆点进度条 */
.room-center {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}
.room-steps {
  display: flex;
  align-items: center;
  gap: 24px;
  list-style: none;
  margin: 0;
  padding: 0;
}
.room-steps li {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 13px;
  color: var(--ink-3);
  white-space: nowrap;
  transition: color 0.25s;
}
.step-orb {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  box-shadow: inset 0 0 0 1.5px currentColor;
  flex: none;
}
.room-steps li[data-state="now"] { color: var(--ink); font-weight: 600; }
.room-steps li[data-state="now"] .step-orb {
  background: #fff;
  box-shadow: 0 0 0 4px rgba(255, 255, 255, 0.13), 0 0 14px rgba(255, 255, 255, 0.62);
}
.room-steps li[data-state="past"] { color: var(--ink-2); }
.room-steps li[data-state="past"] .step-orb {
  width: 14px;
  height: 14px;
  background: rgba(210, 228, 244, 0.2);
  color: var(--ink);
  box-shadow: none;
}
.room-steps li[data-state="skipped"] { color: var(--ink-3); opacity: 0.72; }
.room-steps li[data-state="skipped"] .step-orb {
  box-shadow: inset 0 0 0 1.5px dashed currentColor;
  opacity: 0.6;
}
.skip-stage-btn { min-height: 28px; height: 28px; padding: 0 11px; font-size: 12px; border-radius: 9px; }

/* 右侧时钟与离开复盘 */
.room-right {
  justify-self: end;
  display: flex;
  align-items: center;
  gap: 16px;
}
.room-clock {
  font-size: 24px;
  font-weight: 550;
  line-height: 1;
  color: var(--ink);
  letter-spacing: 0.01em;
}
.room-clock i { opacity: 0.45; margin: 0 1px; }
.room-clock[data-low="true"] { color: #ff8b80; }
.room-mode-pill {
  font-size: 12.5px;
  color: var(--ink-2);
  padding: 5px 11px;
  border-radius: 99px;
  background: rgba(210, 228, 244, 0.07);
  box-shadow: inset 0 0 0 1px rgba(210, 228, 244, 0.1);
  white-space: nowrap;
}
.finish-btn {
  min-height: 36px;
  height: 36px;
  padding: 0 14px;
  font-size: 13px;
  border-radius: 11px;
}

.room-expired-banner {
  margin: 12px 28px 0;
  padding: 11px 16px;
  border-radius: 13px;
  font-size: 13.5px;
  line-height: 1.65;
  color: #ffb8b1;
  background: rgba(210, 65, 58, 0.18);
  border: 1px solid rgba(255, 139, 128, 0.3);
}

/* 主体双栏（60 / 40 呼吸感布局） */
.is-live .workspace-columns.room-body {
  flex: 1;
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) 360px;
  gap: 20px;
  padding: 20px 28px 18px;
  min-height: 0;
  align-items: stretch;
}
@media (min-width: 1400px) {
  .is-live .workspace-columns.room-body {
    grid-template-columns: minmax(0, 1.65fr) 390px;
    gap: 24px;
    padding: 22px 36px 18px;
  }
}

/* 左栏：对话与作答舱 */
.is-live .room-stage {
  margin: 0;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  border-radius: 24px;
  overflow: hidden;
  background: linear-gradient(180deg, rgba(22, 29, 36, 0.62), rgba(13, 18, 23, 0.72));
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.09),
    inset 0 0 0 1px rgba(200, 222, 240, 0.06),
    0 36px 68px -32px #000;
  backdrop-filter: blur(20px);
}
.is-live .room-stage .chat-header {
  padding: 13px 24px;
  min-height: 46px;
  border-bottom: 1px solid rgba(200, 222, 240, 0.08);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}
.chat-header-left { display: flex; align-items: center; gap: 10px; }
.live-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #4e9fe4;
  box-shadow: 0 0 0 3px rgba(78, 159, 228, 0.16), 0 0 10px rgba(78, 159, 228, 0.55);
  transition: background 0.3s, box-shadow 0.3s;
}
.live-dot.is-thinking {
  background: #eab642;
  box-shadow: 0 0 0 4px rgba(234, 182, 66, 0.2), 0 0 12px rgba(234, 182, 66, 0.7);
}
.live-dot.is-listening {
  background: #ff7b72;
  box-shadow: 0 0 0 4px rgba(255, 123, 114, 0.22), 0 0 12px rgba(255, 123, 114, 0.75);
}
.is-live .room-stage h2 {
  font-size: 13.5px;
  font-weight: 550;
  color: var(--ink-2);
}

.is-live .interview-messages {
  flex: 1 1 auto;
  min-height: 380px;
  height: clamp(380px, calc(100dvh - 340px), 740px);
  max-height: none;
  overflow-y: auto;
  padding: 26px 28px;
  display: flex;
  flex-direction: column;
  gap: 24px;
  scrollbar-width: thin;
  scrollbar-color: rgba(200, 222, 240, 0.18) transparent;
}
.is-live .message {
  display: flex;
  gap: 14px;
  max-width: 90%;
  min-width: 0;
  align-items: flex-start;
}
.is-live .message.assistant { align-self: flex-start; }
.is-live .message.user { align-self: flex-end; flex-direction: row-reverse; }
.is-live .message .avatar {
  width: 34px;
  height: 34px;
  flex-shrink: 0;
  border-radius: 11px;
  display: grid;
  place-items: center;
  background: linear-gradient(180deg, rgba(78, 159, 228, 0.24), rgba(78, 159, 228, 0.1));
  color: #b8dcfa;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.14), 0 0 0 1px rgba(78, 159, 228, 0.22);
}
.is-live .message.user .avatar {
  background: rgba(210, 228, 244, 0.1);
  color: var(--ink-2);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.12), 0 0 0 1px rgba(210, 228, 244, 0.12);
}
.is-live .message-body { min-width: 0; display: flex; flex-direction: column; }
.is-live .message.user .message-body { align-items: flex-end; }
.is-live .message-meta {
  font-size: 12px;
  color: var(--ink-3);
  margin-bottom: 7px;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.is-live .message-content {
  font-size: 16px;
  line-height: 1.82;
  color: var(--ink);
  text-wrap: pretty;
  overflow-wrap: anywhere;
  white-space: pre-wrap;
  max-width: 68ch;
  padding: 0;
  border: 0;
  background: transparent;
}
.is-live .message.user .message-content {
  padding: 14px 18px;
  font-size: 15px;
  line-height: 1.78;
  color: #eef3f7;
  border-radius: 18px 6px 18px 18px;
  background: linear-gradient(180deg, rgba(210, 228, 244, 0.12), rgba(210, 228, 244, 0.06));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.12), 0 0 0 1px rgba(210, 228, 244, 0.09);
}
.message-evidence-note { margin-top: 6px; }

/* 面试官思考中脉冲卡片 */
.is-live .interview-thinking {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 16px 20px;
  border-radius: 16px;
  max-width: 78%;
  color: var(--ink);
  background: linear-gradient(180deg, rgba(78, 159, 228, 0.12), rgba(78, 159, 228, 0.05));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.1), 0 0 0 1px rgba(78, 159, 228, 0.22);
}
.is-live .thinking-avatar { width: 32px; height: 32px; flex-shrink: 0; }
.is-live .thinking-body { min-width: 0; }
.is-live .thinking-header { display: flex; align-items: center; gap: 9px; font-size: 14px; color: #c7e3fb; }
.thinking-pulse {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #8cc3ee;
  box-shadow: 0 0 0 0 rgba(140, 195, 238, 0.65);
  animation: prism-think-pulse 1.5s ease-in-out infinite;
}
@keyframes prism-think-pulse {
  0%, 100% { box-shadow: 0 0 0 0 rgba(140, 195, 238, 0.65); transform: scale(0.95); }
  50% { box-shadow: 0 0 0 7px rgba(140, 195, 238, 0); transform: scale(1.1); }
}
.is-live .interview-thinking p { margin-top: 6px; color: var(--ink-2); }
.is-live .interview-thinking .btn { margin-top: 12px; }

/* 底部暗色玻璃作答输入舱 */
.is-live .modern-composer {
  padding: 14px 24px 18px;
  border-top: 1px solid rgba(200, 222, 240, 0.08);
  background: linear-gradient(180deg, rgba(16, 22, 28, 0.35), rgba(10, 14, 18, 0.72));
}
.composer-pill-card {
  display: flex;
  align-items: flex-end;
  gap: 12px;
  padding: 10px 12px 10px 20px;
  min-height: 56px;
  border-radius: 22px;
  background: rgba(210, 228, 244, 0.07);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.09), 0 0 0 1px rgba(210, 228, 244, 0.14);
  transition: box-shadow 0.2s var(--ease-ui), background 0.2s var(--ease-ui);
}
.composer-pill-card:focus-within {
  background: rgba(210, 228, 244, 0.1);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.14),
    0 0 0 1px rgba(140, 195, 238, 0.45),
    0 0 0 4px rgba(78, 159, 228, 0.12);
}
.interview-page .composer-pill-card textarea#interview-answer,
.interview-page .composer-pill-card textarea#interview-answer:focus,
.interview-page .composer-pill-card textarea#interview-answer:focus-visible {
  flex: 1;
  border: 0 !important;
  outline: none !important;
  box-shadow: none !important;
  background: transparent !important;
  padding: 6px 0;
  margin: 0;
  font-size: 15px;
  line-height: 1.65;
  min-height: 36px;
  max-height: 180px;
  field-sizing: content;
  resize: none;
  color: var(--ink);
  caret-color: #fff;
}
.composer-pill-card textarea#interview-answer::placeholder { color: var(--ink-3); font-size: 15px; }
.composer-action-area { display: flex; align-items: center; gap: 8px; flex-shrink: 0; margin: 0; padding-bottom: 1px; }

.composer-send-btn {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  border: 0;
  background: rgba(210, 228, 244, 0.1);
  color: rgba(210, 228, 244, 0.35);
  display: grid;
  place-items: center;
  cursor: not-allowed;
  transition: transform 0.16s var(--ease-ui), background 0.2s var(--ease-ui), box-shadow 0.25s var(--ease-ui), color 0.2s;
}
.composer-send-btn:not(:disabled) {
  color: #10161c;
  background: linear-gradient(180deg, #fff, #d6e1ea);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(255, 255, 255, 0.28), 0 10px 26px -8px rgba(190, 220, 245, 0.52);
  cursor: pointer;
}
.composer-send-btn:hover:not(:disabled) {
  transform: scale(1.05);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 3px rgba(255, 255, 255, 0.14), 0 12px 30px -8px rgba(190, 220, 245, 0.65);
}
.composer-send-btn:active:not(:disabled) { transform: scale(0.96); }
.composer-spinner { width: 15px; height: 15px; border-width: 2px; }

.speech-disclosure {
  margin: 9px 10px 0;
  color: var(--ink-2);
  font-size: 13px;
  line-height: 1.55;
}
.is-live .composer-footer {
  margin-top: 4px;
  padding: 0 10px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  border-top: 0;
  color: var(--ink-3);
  font-size: 12px;
}

/* 右栏：暗色玻璃仪表舱 desk + WebGL 棱面晶体 */
.is-live .interview-inspector.desk {
  display: flex;
  flex-direction: column;
  gap: 14px;
  min-width: 0;
  max-height: calc(100dvh - 190px);
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: rgba(200, 222, 240, 0.16) transparent;
}
.crystal-dock {
  position: relative;
  height: 210px;
  flex: none;
  border-radius: 24px;
  overflow: hidden;
  background: radial-gradient(80% 90% at 50% 42%, rgba(30, 42, 54, 0.72), rgba(12, 17, 22, 0.92));
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.1),
    inset 0 0 0 1px rgba(200, 222, 240, 0.06),
    0 28px 56px -28px #000;
}
.desk-crystal {
  position: absolute;
  inset: 0;
}
.desk-crystal :deep(canvas) {
  mask: linear-gradient(transparent 0%, #000 12%, #000 72%, transparent 100%);
  -webkit-mask: linear-gradient(transparent 0%, #000 12%, #000 72%, transparent 100%);
}
.crystal-status {
  position: absolute;
  left: 50%;
  bottom: 12px;
  transform: translateX(-50%);
  padding: 3px 12px;
  border-radius: 99px;
  font-size: 12px;
  font-weight: 550;
  color: var(--ink-2);
  background: rgba(14, 20, 26, 0.72);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.1), 0 0 0 1px rgba(210, 228, 244, 0.1);
  backdrop-filter: blur(12px);
  white-space: nowrap;
  pointer-events: none;
  transition: color 0.25s, box-shadow 0.25s;
}
.crystal-status.is-active {
  color: var(--ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.18), 0 0 16px rgba(140, 195, 238, 0.3);
}

.desk-context-card {
  border-radius: 22px;
  background: linear-gradient(180deg, rgba(27, 35, 43, 0.78), rgba(17, 23, 29, 0.88));
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.09),
    inset 0 0 0 1px rgba(200, 222, 240, 0.06),
    0 28px 56px -28px #000;
  backdrop-filter: blur(18px);
  overflow: hidden;
}
.desk-context-card .inspector-heading {
  display: flex;
  justify-content: space-between;
  align-items: center;
  min-height: 42px;
  padding: 10px 18px;
  border-bottom: 1px solid rgba(200, 222, 240, 0.08);
}
.desk-context-card .inspector-heading h2 { font-size: 13px; font-weight: 600; color: var(--ink); }
.inspector-context { padding: 16px 18px; }
.inspector-context h3 { font-size: 15.5px; color: var(--ink); }
.inspector-context .form-help { font-size: 12.5px; color: var(--ink-3); }
.context-data {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px;
  margin: 14px 0;
  padding-block: 12px;
  border-block: 1px solid rgba(200, 222, 240, 0.08);
}
.context-data dt { font-size: 12px; color: var(--ink-3); }
.context-data dd { margin: 4px 0 0; font-size: 22px; font-weight: 600; color: var(--ink); line-height: 1.2; }
.context-project-title { font-size: 13.5px; font-weight: 600; color: var(--ink); margin: 4px 0; }
.context-project-brief { font-size: 13px; line-height: 1.65; color: var(--ink-2); white-space: pre-wrap; overflow-wrap: anywhere; margin-bottom: 8px; }
.context-note { margin-top: 8px; line-height: 1.65; }

.interview-inspector :deep(.source-code) {
  margin: 0;
  border: 0;
  border-top: 1px solid rgba(200, 222, 240, 0.08);
  border-radius: 0;
  background: transparent;
  box-shadow: none;
  padding: 14px 18px;
}
.interview-inspector :deep(.interview-sources) {
  margin: 0;
  padding: 0;
}

/* 页脚 Token 与模型调用统计 */
.footer-note { margin-top: 22px; font-size: 12px; color: var(--ink-3); display: flex; align-items: center; flex-wrap: wrap; gap: 6px 14px; line-height: 1.7; }
.room-footer {
  margin-top: 0;
  padding: 10px 28px 18px;
  border-top: 1px solid rgba(200, 222, 240, 0.06);
  color: var(--ink-3);
}

/* 响应式 */
@media (max-width: 1120px) {
  .room-top { grid-template-columns: 1fr auto; }
  .room-center { grid-column: 1 / -1; order: 3; flex-direction: row; flex-wrap: wrap; justify-content: flex-start; }
  .room-center-spacer { display: none; }
}
@media (max-width: 1000px) {
  .is-live .workspace-columns.room-body {
    grid-template-columns: minmax(0, 1fr);
    padding: 16px 18px;
  }
  .is-live .interview-inspector.desk { max-height: none; }
  .is-live .interview-messages { height: auto; min-height: 300px; max-height: 60dvh; }
}
@media (max-width: 760px) {
  .interview-session-page:not(.is-room-page) { padding: 16px 14px 64px; }
  .interview-summary-grid { grid-template-columns: minmax(0, 1fr); }
  .interview-rounds { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .interview-steps li { flex-basis: 130px; }
  .room-top {
    grid-template-columns: minmax(0, 1fr);
    padding: 12px 16px;
    gap: 10px;
  }
  .room-who { width: 100%; align-items: flex-start; }
  .room-who-text { flex: 1; min-width: 0; }
  .room-who-title h1 { font-size: 15px; line-height: 1.4; white-space: normal; word-break: keep-all; overflow-wrap: break-word; }
  .room-who small { white-space: normal; }
  .room-steps { gap: 12px; flex-wrap: wrap; }
  .room-right {
    justify-self: stretch;
    width: 100%;
    justify-content: space-between;
    flex-wrap: wrap;
    gap: 8px;
    padding-top: 8px;
    border-top: 1px solid rgba(200, 222, 240, 0.08);
  }
  .room-clock { font-size: 18px; }
  .room-footer { padding: 10px 16px 24px; }
  .is-live .interview-messages { padding: 18px 16px; }
  .is-live .modern-composer { padding: 12px 14px 16px; }
  .interview-page .composer-pill-card textarea#interview-answer { font-size: 16px; }
  .crystal-dock { height: 180px; }
}
</style>
