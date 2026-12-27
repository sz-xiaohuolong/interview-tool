<script setup lang="ts">
import { computed, onMounted, onUnmounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, Zap } from 'lucide-vue-next'
import Notice from '../../components/common/Notice.vue'
import { agentTopicLabels, createSession, getAgentPracticeOptions, getInterviewStatus, isAgentRole, requestId } from '../../api/interviews'
import { errorMessage } from '../../api'
import { onModelConfigurationChanged } from '../../model-settings'
import type { AgentPracticeOptions, AgentPracticePreference, InterviewConfig, InterviewStatus } from '../../models/interview'

const route = useRoute(), router = useRouter()
const roles = ['Java 后端工程师', '大模型应用 / Agent 开发工程师']
const initialRole = String(route.query.role || '')
const selectedRole = ref(!initialRole || roles.includes(initialRole) ? initialRole : 'CUSTOM')
const customRole = ref(roles.includes(initialRole) ? '' : initialRole)
const questionCount = ref(5), level = ref(['INTERN', 'JUNIOR', 'SENIOR'].includes(String(route.query.level)) ? String(route.query.level) : 'JUNIOR')
const role = computed(() => selectedRole.value === 'CUSTOM' ? customRole.value.trim() : selectedRole.value)
const agentRole = computed(() => isAgentRole(role.value))
const initialTopics = String(route.query.topics || '')
  .split(',')
  .map(item => item.trim())
  .filter(item => item in agentTopicLabels)
const initialPreference: AgentPracticePreference = route.query.preference === 'REVIEW' ? 'REVIEW' : 'NEW_FIRST'
const agentTopics = ref<string[]>(Array.from(new Set(initialTopics)))
const practicePreference = ref<AgentPracticePreference>(initialPreference)
const autoOpenAdvanced = Boolean(initialTopics.length || route.query.preference === 'REVIEW' || route.query.level)
const config = computed<InterviewConfig>(() => ({
  sessionType: 'QUICK', role: role.value, level: level.value, plannedQuestionCount: questionCount.value, resumeId: '', jdId: '', jd: '',
  ...(agentRole.value ? { agentTopics: [...agentTopics.value], practicePreference: practicePreference.value } : {}),
}))
const health = ref<InterviewStatus | null>(null)
const state = reactive({ loading: true, busy: false, error: '' })
const reviewCheck = ref<{ fingerprint: string; options: AgentPracticeOptions } | null>(null)
const needsReviewAcknowledgement = computed(() => !!reviewCheck.value?.options.canStart && !!reviewCheck.value.options.requiresAcknowledgement)
let pending: { fingerprint: string; id: string } | null = null
let disposed = false
onUnmounted(() => { disposed = true })
watch([selectedRole, customRole, questionCount, level, () => agentTopics.value.join(','), practicePreference], () => {
  reviewCheck.value = null
  pending = null
}, { flush: 'sync' })
async function readStatus() {
  try { health.value = await getInterviewStatus() } catch (error) { state.error = errorMessage(error) }
  finally { state.loading = false }
}
onMounted(readStatus)
onModelConfigurationChanged(readStatus)
async function start() {
  if (!role.value || state.busy || state.loading || health.value?.configured === false) return
  const currentConfig = { ...config.value }
  const fingerprint = JSON.stringify(currentConfig)
  state.busy = true; state.error = ''
  try {
    if (agentRole.value && practicePreference.value === 'REVIEW') {
      if (reviewCheck.value?.fingerprint === fingerprint && needsReviewAcknowledgement.value) {
        currentConfig.acceptReviewFill = true
        currentConfig.expectedNewSupplementCount = reviewCheck.value.options.newSupplementCount
      } else {
        const options = await getAgentPracticeOptions({ role: currentConfig.role, level: currentConfig.level, plannedQuestionCount: questionCount.value, agentTopics: currentConfig.agentTopics || [] })
        if (disposed || JSON.stringify(config.value) !== fingerprint) return
        reviewCheck.value = { fingerprint, options }
        if (!options.eligible || !options.canStart || options.requiresAcknowledgement) return
      }
    }
    const creationFingerprint = JSON.stringify(currentConfig)
    if (pending?.fingerprint !== creationFingerprint) pending = { fingerprint: creationFingerprint, id: requestId() }
    const session = await createSession(currentConfig, pending.id)
    if (disposed) return
    pending = null
    await router.push(`/interviews/${encodeURIComponent(session.id)}`)
  } catch (error) { reviewCheck.value = null; state.error = errorMessage(error) } finally { state.busy = false }
}
</script>

<template>
  <div class="page quick-practice-page configure-page">
    <header class="page-heading"><h1>快速练习，从一道技术问题开始。</h1><p>选好岗位和题量，围绕技术原理与工程场景连续问答。</p></header>
    <Notice :message="state.error" kind="error" />
    <Notice v-if="health?.provider === 'mock'" kind="warning" message="当前为 Mock 测试模式，合成结果仅验证流程，不代表真实模型质量。" />
    <Notice v-if="health?.configured === false" kind="warning" message="模型服务尚未配置，请先通过模型配置入口配置服务再开始。" />
    <div class="two-columns configure-layout">
      <form class="plate quick-card" @submit.prevent="start">
        <div class="heading-row quick-head">
          <h2>本次想练什么？</h2>
          <span class="quick-zap" aria-hidden="true"><Zap :size="18" /></span>
        </div>
        <fieldset :disabled="state.busy" class="quick-fields">
          <legend class="sr-only">快速练习配置</legend>
          <div class="form-field">
            <label for="quick-role">目标岗位</label>
            <select id="quick-role" v-model="selectedRole" required>
              <option value="" disabled>请选择岗位方向</option>
              <option v-for="item in roles" :key="item">{{ item }}</option>
              <option value="CUSTOM">自定义岗位</option>
            </select>
          </div>
          <div v-if="selectedRole === 'CUSTOM'" class="form-field">
            <label for="quick-custom-role">岗位名称</label>
            <input id="quick-custom-role" v-model="customRole" required maxlength="120" placeholder="例如：数据平台工程师" />
          </div>
          <div class="form-field">
            <label for="quick-question-count">主问题数量</label>
            <select id="quick-question-count" v-model.number="questionCount">
              <option :value="3">3 题</option>
              <option :value="5">5 题</option>
              <option :value="8">8 题</option>
            </select>
            <p class="form-help">每道主问题最多追问两次，追问不计入主问题数；可随时结束并复盘。</p>
          </div>
          <details class="quick-level" :open="autoOpenAdvanced || undefined">
            <summary>{{ agentRole ? '调整职级、主题与练习偏好' : '调整目标职级' }}</summary>
            <div class="quick-level-body">
              <div class="form-field">
                <label for="quick-level">目标职级</label>
                <select id="quick-level" v-model="level">
                  <option value="INTERN">实习生</option>
                  <option value="JUNIOR">初级</option>
                  <option value="SENIOR">中高级</option>
                </select>
                <p class="form-help">默认初级，面试官会结合你的实际回答选择追问深度。</p>
              </div>
              <fieldset v-if="agentRole" class="quick-topics" data-agent-topics>
                <legend>Agent 练习主题（可多选）</legend>
                <p class="form-help">不选时自动综合抽查；选中后从所选范围安排问题。题量少于主题数时轮换抽查，全选也不保证一场覆盖全部主题；实际考点覆盖在复盘中查看。</p>
                <div class="quick-topic-options">
                  <label v-for="(label, id) in agentTopicLabels" :key="id" :for="`quick-topic-${id}`">
                    <input :id="`quick-topic-${id}`" v-model="agentTopics" type="checkbox" name="agentTopics" :value="id" />
                    <span>{{ label }}</span>
                  </label>
                </div>
              </fieldset>
              <div v-if="agentRole" class="form-field">
                <label for="quick-practice-preference">练习偏好</label>
                <select id="quick-practice-preference" v-model="practicePreference">
                  <option value="NEW_FIRST">未练优先</option>
                  <option value="REVIEW">复习已练考点</option>
                </select>
                <p class="form-help">默认优先选择未练考点；复习会先检查当前主题的已练记录。</p>
              </div>
            </div>
          </details>
        </fieldset>
        <div v-if="reviewCheck" class="quick-review-options" data-review-options role="status" aria-live="polite">
          <p v-if="reviewCheck.options.message">{{ reviewCheck.options.message }}</p>
          <p v-if="needsReviewAcknowledgement">已有 {{ reviewCheck.options.reviewAvailable }} 道复习考点，将补充 {{ reviewCheck.options.newSupplementCount }} 道新考点。请确认后开始。</p>
          <button v-if="!reviewCheck.options.canStart" type="button" class="btn btn-glass btn-secondary" data-switch-new-first :disabled="state.busy" @click="practicePreference = 'NEW_FIRST'">切换为未练优先</button>
        </div>
        <button type="submit" class="btn btn-ink btn-primary btn-lg btn-wide quick-start" :disabled="!role || state.busy || state.loading || health?.configured === false">
          <span v-if="state.busy || state.loading" class="spinner"></span>
          <span>{{ state.busy ? '正在准备练习…' : state.loading ? '正在检查模型配置…' : needsReviewAcknowledgement ? '确认补新并开始练习' : '开始快速练习' }}</span>
          <ArrowRight v-if="!state.busy && !state.loading" :size="17" aria-hidden="true" />
        </button>
      </form>
      <aside class="configure-aside">
        <div class="plate quick-aside-plate">
          <h2>把技术思路讲清楚。</h2>
          <ol class="prism-steps">
            <li><i class="step-dot num">1</i><span>无需上传资料，也无需准备自我介绍。</span></li>
            <li><i class="step-dot num">2</i><span>从岗位技术与工程场景切入，每次回答一个问题。</span></li>
            <li><i class="step-dot num">3</i><span>练习中保持面试节奏，结束后统一查看反馈与具体依据。</span></li>
            <li><i class="step-dot num">4</i><span>自动保存对话，可从统一历史继续或回看复盘。</span></li>
          </ol>
          <nav class="quick-links" aria-label="其他面试方式">
            <RouterLink to="/interviews" class="pill-link">综合面试</RouterLink>
            <RouterLink to="/configure/project" class="pill-link">项目深挖</RouterLink>
            <RouterLink to="/configure/resume" class="pill-link">简历押题</RouterLink>
            <RouterLink to="/history?tab=coverage" class="pill-link">考点覆盖</RouterLink>
            <RouterLink to="/history" class="pill-link">全部历史</RouterLink>
          </nav>
        </div>
      </aside>
    </div>
  </div>
</template>

<style scoped>
.quick-card { padding: 26px 28px; }
.quick-head {
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
  margin-bottom: 20px;
}
.quick-head h2 { font-size: 19px; color: var(--ink); }
.quick-zap {
  width: 34px;
  height: 34px;
  border-radius: 11px;
  display: grid;
  place-items: center;
  color: var(--ink);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.94), rgba(226, 236, 245, 0.72));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px var(--line);
}
.quick-fields { border: 0; padding: 0; margin: 0; min-width: 0; }
.quick-fields select, .quick-fields input { border-radius: 13px; }
.quick-level {
  margin-top: 20px;
  border-radius: 15px;
  background: rgba(255, 255, 255, 0.56);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.85), 0 0 0 1px var(--line);
  overflow: hidden;
}
.quick-level summary {
  cursor: pointer;
  min-height: 46px;
  padding: 0 16px;
  display: flex;
  align-items: center;
  font-size: 14px;
  font-weight: 550;
  color: var(--ink);
  user-select: none;
}
.quick-level summary::marker { color: var(--ink-3); }
.quick-level[open] summary { border-bottom: 1px solid var(--line); }
.quick-level-body { padding: 16px; display: flex; flex-direction: column; gap: 18px; }
.quick-level-body .form-field { margin-bottom: 0; }
.quick-topics { border: 0; padding: 0; margin: 0; min-width: 0; }
.quick-topics legend { font-size: 13.5px; font-weight: 550; color: var(--ink-2); margin-bottom: 4px; }
.quick-topic-options { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 8px; margin-top: 10px; }
.quick-topic-options label {
  display: flex;
  gap: 10px;
  align-items: center;
  min-height: 42px;
  padding: 6px 12px;
  margin: 0;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.72);
  box-shadow: inset 0 0 0 1px var(--line);
  color: var(--ink-2);
  font-weight: 500;
  cursor: pointer;
  overflow-wrap: anywhere;
  transition: background 0.15s, box-shadow 0.15s, color 0.15s;
}
.quick-topic-options label:hover { background: #fff; color: var(--ink); }
.quick-topic-options label:has(input:checked) {
  background: #fff;
  color: var(--ink);
  box-shadow: inset 0 0 0 1.5px var(--ink), 0 4px 10px -6px rgba(20, 40, 60, 0.3);
}
.quick-topic-options input { width: 17px; height: 17px; padding: 0; margin: 0; flex-shrink: 0; accent-color: var(--ink); }
.quick-review-options {
  margin-top: 20px;
  padding: 16px 18px;
  border-radius: 15px;
  background: rgba(255, 255, 255, 0.74);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(70, 163, 228, 0.25);
}
.quick-review-options p { margin: 0 0 12px; line-height: 1.7; font-size: 13.5px; color: var(--ink-2); }
.quick-start { margin-top: 22px; }
.quick-aside-plate { padding: 24px; }
.quick-aside-plate h2 { font-size: 18px; color: var(--ink); margin-bottom: 14px; }
.prism-steps {
  list-style: none;
  padding: 0;
  margin: 0 0 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.prism-steps li { display: flex; align-items: flex-start; gap: 12px; font-size: 13.5px; line-height: 1.65; color: var(--ink-2); }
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
.quick-links { display: flex; flex-wrap: wrap; gap: 8px; }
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
.quick-practice-page :is(button, a, input, select, summary):focus-visible { outline: 2px solid var(--f3); outline-offset: 3px; }
@media (max-width: 600px) { .quick-card { padding: 20px 18px; } .quick-aside-plate { padding: 20px 18px; } }
@media (max-width: 480px) { .quick-topic-options { grid-template-columns: minmax(0, 1fr); } }
</style>
