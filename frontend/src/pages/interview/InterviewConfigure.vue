<script setup lang="ts">
import { onModelConfigurationChanged } from '../../model-settings'
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight } from 'lucide-vue-next'
import { request, errorMessage } from '../../api'
import type { Material } from '../../types'
import Notice from '../../components/common/Notice.vue'
import ConfigurationFields from '../../components/interview/InterviewConfigurationFields.vue'
import { createSession, displayDate, getInterviewStatus, levelLabels, listSessions, requestId, statusLabels } from '../../api/interviews'
import type { InterviewConfig, InterviewSessionSummary, InterviewStatus } from '../../models/interview'

const route = useRoute(), router = useRouter()
const focus = String(route.query.focus || '').trim()
const config = ref<InterviewConfig>({ role: String(route.query.role || ''), level: String(route.query.level || ''), resumeId: String(route.query.resumeId || ''), jdId: '', jd: focus ? `重点补强方向：${focus}` : '', plannedQuestionCount: 8, interviewMode: 'TRAINING', timeLimitMinutes: 30, projectId: String(route.query.projectId || ''), projectBrief: '' })
const materials = ref<Material[]>([]), sessions = ref<InterviewSessionSummary[]>([]), health = ref<InterviewStatus | null>(null)
const state = reactive({ busy: false, loading: true, error: '', historyError: '', materialError: '' })
const valid = computed(() => !!config.value.role.trim() && ['INTERN', 'JUNIOR', 'SENIOR'].includes(config.value.level))
const generic = computed(() => !config.value.resumeId && !config.value.jdId && !config.value.jd.trim() && !config.value.projectId && !config.value.projectBrief?.trim())
let pending: { fingerprint: string; id: string } | null = null

const TINTS = ['#1d4e6e', '#2f5d50', '#4c3f7a', '#6b4432', '#264653']
function roleMark(role: string) {
  const clean = role.trim()
  return clean ? clean.slice(0, 1).toUpperCase() : '面'
}
function roleTint(role: string) {
  let hash = 0
  for (let i = 0; i < role.length; i++) hash = (hash * 31 + role.charCodeAt(i)) >>> 0
  return TINTS[hash % TINTS.length]
}

onModelConfigurationChanged(async () => { try { health.value = await getInterviewStatus() } catch { health.value = null } })
onMounted(async () => {
  const results = await Promise.allSettled([request<Material[]>('/materials'), listSessions(), getInterviewStatus()])
  if (results[0].status === 'fulfilled') materials.value = results[0].value
  else state.materialError = `${errorMessage(results[0].reason)} 暂时无法选择资料，可刷新重试或进行通用练习。`
  if (results[1].status === 'fulfilled') sessions.value = results[1].value.filter(session => !session.sessionType || session.sessionType === 'COMPREHENSIVE')
  else state.historyError = errorMessage(results[1].reason)
  if (results[2].status === 'fulfilled') health.value = results[2].value
  state.loading = false
})

async function prepare() {
  if (!valid.value || state.busy) return
  state.busy = true; state.error = ''
  const fingerprint = JSON.stringify(config.value)
  if (pending?.fingerprint !== fingerprint) pending = { fingerprint, id: requestId() }
  try {
    const created = await createSession(config.value, pending.id)
    pending = null
    await router.push(`/interviews/${encodeURIComponent(created.id)}`)
  } catch (error) { state.error = errorMessage(error) } finally { state.busy = false }
}
</script>

<template>
  <div class="page interview-page configure-page">
    <header class="page-heading">
      <h1>先理解你的经历，再深入面试。</h1>
      <p>结合简历、目标岗位与可回查的技术资料，围绕真实职责、选型权衡和异常处理提问。</p>
    </header>
    <Notice :message="state.error" kind="error" />
    <Notice :message="state.materialError" kind="warning" />
    <Notice v-if="health?.provider === 'mock'" kind="warning" message="当前为 Mock 测试模式，合成结果仅验证流程，不代表真实模型质量。" />
    <Notice v-if="health && !health.configured" kind="warning" message="模型服务尚未配置。请先配置服务再开始，不会自动切换为 Mock。" />
    <div class="two-columns configure-layout">
      <form class="plate config-card" @submit.prevent="prepare">
        <div class="heading-row config-head">
          <h2>本场面试配置</h2>
          <span v-if="state.loading" class="tiny muted" role="status">正在读取资料…</span>
        </div>
        <ConfigurationFields v-model="config" :materials="materials" :disabled="state.busy" />
        <div class="config-feedback">
          <Notice v-if="generic" message="未选择简历或 JD，本场将作为通用基准摸底，不会推断你的项目经历。" />
          <p v-else-if="!config.resumeId" class="form-help">本场围绕岗位要求展开，不会推断你没有提供的项目经历。</p>
        </div>
        <button
          class="btn btn-ink btn-primary btn-lg btn-wide prepare-btn"
          type="submit"
          data-action="prepare"
          :disabled="state.busy || !valid || state.loading || health?.configured === false"
        >
          <span v-if="state.busy" class="spinner"></span>
          <span>{{ state.busy ? '正在创建准备任务…' : '进入深度准备' }}</span>
          <ArrowRight v-if="!state.busy" :size="17" aria-hidden="true" />
        </button>
      </form>
      <aside class="configure-aside">
        <div class="plate aside-plate">
          <h2>让准备充分，让对话流畅。</h2>
          <ol class="prism-steps">
            <li><i class="step-dot num">1</i><span>深度分析简历与岗位，预取相关技术资料，通常需要 1～3 分钟。</span></li>
            <li><i class="step-dot num">2</i><span>查看简短摘要，纠正职责误解后，一键确认开考。</span></li>
            <li><i class="step-dot num">3</i><span>逐题对话，优先复用本场资料；回答提交后立即显示思考状态。</span></li>
            <li><i class="step-dot num">4</i><span>结束后异步查证复盘，关键评价可以回查具体来源。</span></li>
          </ol>
          <p class="form-help">准备和复盘期间可以离开页面，稍后从下面的记录继续。</p>
        </div>
        <div class="plate aside-plate">
          <h3>继续使用已有功能</h3>
          <nav class="interview-links" aria-label="已有练习入口">
            <RouterLink to="/configure/quick" class="pill-link">快速练习</RouterLink>
            <RouterLink to="/configure/resume" class="pill-link">简历押题</RouterLink>
            <RouterLink to="/configure/project" class="pill-link">项目深挖</RouterLink>
            <RouterLink to="/review" class="pill-link">专项训练</RouterLink>
            <RouterLink to="/history" class="pill-link">原有面试历史</RouterLink>
          </nav>
        </div>
      </aside>
    </div>
    <section class="section" aria-labelledby="interview-recent-title">
      <div class="heading-row">
        <h2 id="interview-recent-title">综合面试记录</h2>
        <span class="tiny muted">准备、面试和复盘均可恢复</span>
      </div>
      <Notice :message="state.historyError" kind="error" />
      <p v-if="!state.loading && !sessions.length && !state.historyError" class="plate empty-records muted">还没有综合面试记录。</p>
      <div v-if="sessions.length" class="plate going-list interview-history">
        <article v-for="item in sessions" :key="item.id" class="going-row interview-history-row">
          <div class="going-main">
            <i class="mark" :style="{ '--tint': roleTint(item.role) }" aria-hidden="true">{{ roleMark(item.role) }}</i>
            <div class="going-info">
              <h3>{{ item.role }} · {{ levelLabels[item.level] || item.level }}</h3>
              <p class="tiny muted">
                <span>{{ displayDate(item.createdAt) }}</span>
                <span class="badge" :class="item.status === 'REPORT_READY' ? '' : 'badge-gray'">{{ statusLabels[item.status] || '任务处理中' }}</span>
                <span v-if="item.mock" class="badge badge-orange">Mock 测试</span>
              </p>
            </div>
          </div>
          <RouterLink :to="`/interviews/${encodeURIComponent(item.id)}`" class="btn btn-glass btn-secondary btn-sm">
            {{ item.status === 'REPORT_READY' ? '查看复盘' : '继续查看' }}
          </RouterLink>
        </article>
      </div>
    </section>
  </div>
</template>

<style scoped>
.config-card {
  padding: 26px 28px;
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.config-head {
  margin-bottom: 2px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
}
.config-head h2 { font-size: 19px; color: var(--ink); }
.config-feedback :deep(.notice) { margin-bottom: 0; }
.prepare-btn { margin-top: 6px; }
.aside-plate { padding: 22px 24px; }
.aside-plate h2 { font-size: 18px; color: var(--ink); margin-bottom: 14px; }
.aside-plate h3 { font-size: 15px; color: var(--ink); margin-bottom: 12px; }
.prism-steps {
  list-style: none;
  padding: 0;
  margin: 0 0 14px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.prism-steps li {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--ink-2);
}
.step-dot {
  flex: none;
  width: 24px;
  height: 24px;
  margin-top: 1px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 600;
  color: var(--ink);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.95), rgba(226, 234, 240, 0.72));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.1), 0 2px 5px -2px rgba(30, 52, 72, 0.18);
}
.interview-links { display: flex; flex-wrap: wrap; gap: 8px; }
.pill-link {
  display: inline-flex;
  align-items: center;
  min-height: 36px;
  padding: 0 14px;
  border-radius: 99px;
  font-size: 13px;
  font-weight: 550;
  color: var(--ink-2);
  background: rgba(255, 255, 255, 0.65);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px var(--line);
  transition: background 0.16s, color 0.16s, box-shadow 0.16s;
}
.pill-link:hover {
  background: #fff;
  color: var(--ink);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.18), 0 4px 10px -6px rgba(30, 52, 72, 0.3);
}
.empty-records { padding: 26px 24px; font-size: 14px; }
.going-list { padding: 6px 20px; }
.going-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  padding: 16px 4px;
  border-bottom: 1px solid var(--line);
}
.going-row:last-child { border-bottom: 0; }
.going-main { display: flex; align-items: center; gap: 14px; min-width: 0; flex: 1; }
.going-info { min-width: 0; }
.going-info h3 { font-size: 15px; color: var(--ink); overflow-wrap: anywhere; }
.going-info p { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 10px; margin-top: 5px; }
.interview-page .btn { min-height: 42px; }
.interview-page :is(a, button):focus-visible { outline: 2px solid var(--f3); outline-offset: 3px; }
@media (max-width: 600px) {
  .config-card { padding: 20px 18px; }
  .aside-plate { padding: 18px; }
  .going-list { padding: 4px 14px; }
}
</style>
