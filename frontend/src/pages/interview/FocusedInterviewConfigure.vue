<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ArrowRight, RefreshCw, CircleCheck, FileText, Layers, SlidersHorizontal, Zap, ChevronDown, ChevronUp, ShieldAlert, Lightbulb, MessageCircle, Sparkles, Target, Compass, Minimize2, Maximize2 } from 'lucide-vue-next'
import { request, post, errorMessage } from '../../api'
import { createSession, requestId } from '../../api/interviews'
import type { Material, Prediction } from '../../types'
import PrismFacetTag from '../../components/prism/PrismFacetTag.vue'
import Notice from '../../components/common/Notice.vue'
import EmptyState from '../../components/common/EmptyState.vue'
import LoadingState from '../../components/common/LoadingState.vue'

const route = useRoute(), router = useRouter()
const mode = computed(() => route.params.mode as string)
const isResume = computed(() => mode.value === 'resume')
const materials = ref<Material[]>([]), jds = ref<Material[]>([]), selected = ref(String(route.query.materialId || ''))
const loading = ref(true), busy = ref(false), error = ref(''), prediction = ref<Prediction | null>(null)
const sourceRole = String(route.query.role || '大模型应用 / Agent 开发工程师')
const isPresetRole = ['大模型应用 / Agent 开发工程师', 'Java 后端工程师'].includes(sourceRole)
const selectedRole = ref(isPresetRole ? sourceRole : '自定义岗位'), customRole = ref(isPresetRole ? '' : sourceRole)
const sourceLevel = String(route.query.level || 'JUNIOR')
const level = ref(['INTERN', 'JUNIOR', 'SENIOR'].includes(sourceLevel) ? sourceLevel : 'JUNIOR'), plannedQuestionCount = ref(5), jdId = ref('')
const focus = String(route.query.focus || '').trim()
const jd = ref(focus && !isResume.value ? `重点补强方向：${focus}` : '')
const role = computed(() => selectedRole.value === '自定义岗位' ? customRole.value.trim() : selectedRole.value)
const titles: Record<string, string> = { resume: '让简历里的每一行，都经得起追问。', project: '把做过的项目，真正讲透。' }
const notes: Record<string, string> = { resume: '从真实经历中提炼值得准备的问题，逐题开启单题模拟追问与复盘。', project: '围绕项目背景、实现细节、源码依据与方案权衡，进行多轮深度对话。' }
const selectedMaterial = computed(() => materials.value.find(m => m.id === selected.value))
const truncated = computed(() => selectedMaterial.value?.documents.some(d => d.truncated))
const ready = computed(() => !!role.value && !!selected.value)
const comprehensiveLink = computed(() => ({
  path: '/interviews',
  query: {
    ...(selected.value ? { resumeId: selected.value } : {}),
    ...(role.value ? { role: role.value } : {}),
    level: level.value,
  },
}))
let pendingProject: { fingerprint: string; id: string } | null = null

// 交互增强与折叠状态
const showConfigDrawer = ref(false)
const showAllRisks = ref(false)
const expandedQuestions = ref<Record<string, boolean>>({})

function toggleQuestion(qid: string) {
  expandedQuestions.value[qid] = !expandedQuestions.value[qid]
}

function expandAllQuestions() {
  if (!prediction.value?.questions) return
  const allOpen = prediction.value.questions.every(q => expandedQuestions.value[q.id])
  const target = !allOpen
  prediction.value.questions.forEach(q => {
    expandedQuestions.value[q.id] = target
  })
}

function parseRisk(risk: string) {
  const idx = risk.indexOf('：') !== -1 ? risk.indexOf('：') : risk.indexOf(':')
  if (idx !== -1) {
    return {
      tag: risk.slice(0, idx).trim(),
      desc: risk.slice(idx + 1).trim()
    }
  }
  return {
    tag: '重点备查',
    desc: risk
  }
}

async function loadPredictions() {
  prediction.value = null
  if (!isResume.value || !selected.value) return
  const id = selected.value
  try {
    const list = await request<Prediction[]>(`/predictions?resumeId=${encodeURIComponent(id)}`)
    if (selected.value === id) {
      prediction.value = list[0] || null
      // 默认展开第一道题作为体验引导
      if (prediction.value?.questions?.[0]) {
        expandedQuestions.value[prediction.value.questions[0].id] = true
      }
    }
  } catch (e) {
    error.value = errorMessage(e)
  }
}

watch(selected, loadPredictions)
watch(jdId, id => { if (id) jd.value = jds.value.find(m => m.id === id)?.content || '' })

onMounted(async () => {
  try {
    const all = await request<Material[]>('/materials')
    jds.value = all.filter(m => m.kind === 'JD')
    materials.value = all.filter(m => m.kind === (isResume.value ? 'RESUME' : 'PROJECT'))
    if (!materials.value.some(m => m.id === selected.value)) {
      selected.value = materials.value[0]?.id || ''
    }
    await loadPredictions()
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    loading.value = false
  }
})

async function startProject() {
  if (busy.value || !ready.value || isResume.value) return
  busy.value = true
  error.value = ''
  const payload = {
    sessionType: 'PROJECT' as const,
    role: role.value,
    level: level.value,
    resumeId: '',
    jdId: jdId.value,
    jd: jd.value,
    projectId: selected.value,
    plannedQuestionCount: plannedQuestionCount.value,
  }
  const fingerprint = JSON.stringify(payload)
  if (pendingProject?.fingerprint !== fingerprint) pendingProject = { fingerprint, id: requestId() }
  try {
    const created = await createSession(payload, pendingProject.id)
    pendingProject = null
    await router.push(`/interviews/${encodeURIComponent(created.id)}`)
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

async function startSingle(predictionId: string, questionId?: string) {
  if (busy.value || !predictionId || !questionId) return
  busy.value = true
  error.value = ''
  try {
    const created = await createSession({
      sessionType: 'SINGLE',
      role: role.value,
      level: level.value,
      resumeId: '',
      jdId: '',
      jd: '',
      predictionId,
      questionId,
    }, requestId())
    await router.push(`/interviews/${encodeURIComponent(created.id)}`)
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}

async function predict() {
  if (busy.value || !ready.value) return
  busy.value = true
  error.value = ''
  try {
    prediction.value = await post<Prediction>('/predictions', {
      resumeId: selected.value,
      role: role.value,
      jd: jd.value
    })
    showConfigDrawer.value = false
    // 默认展开第1道题
    if (prediction.value?.questions?.[0]) {
      expandedQuestions.value[prediction.value.questions[0].id] = true
    }
  } catch (e) {
    error.value = errorMessage(e)
  } finally {
    busy.value = false
  }
}
</script>

<template>
  <div class="page configure-page configure-delight">
    <!-- 页面标题与专项目标 -->
    <header class="page-heading">
      <div class="heading-content">
        <h1>{{ titles[mode] }}</h1>
        <p>{{ notes[mode] }}</p>
      </div>
      <div v-if="focus" class="focus-pill">
        <Target :size="16" />
        <span>专项攻坚：{{ focus }}</span>
      </div>
    </header>

    <Notice :message="error" kind="error" />
    <LoadingState v-if="loading" label="正在加载面试配置与分析数据…" />

    <div v-else class="configure-body">
      <!-- 场景 A：已有押题成果态（isResume && prediction）时的顶置画像卡 -->
      <section v-if="isResume && prediction" class="plate profile-hero-card">
        <div class="hero-left">
          <div class="resume-avatar">
            <FileText :size="28" />
          </div>
          <div class="resume-info">
            <div class="resume-headline">
              <h2 class="resume-name">{{ selectedMaterial?.name || '已选简历' }}</h2>
              <span class="role-badge">{{ role }}</span>
              <span class="status-badge" :class="prediction.mock ? 'badge-mock' : 'badge-ready'">
                <CircleCheck :size="14" />
                {{ prediction.mock ? 'Mock 模拟评估' : '10 道针对性押题已就绪' }}
              </span>
            </div>
            <p class="resume-subtext">
              已挂载 {{ selectedMaterial?.documents.length || 1 }} 份材料快照 · 深度匹配真实面试官高频追问点与防虚报考查
            </p>
          </div>
        </div>
        <div class="hero-actions">
          <button
            type="button"
            class="btn btn-glass btn-sm toggle-config-btn"
            :class="{ active: showConfigDrawer }"
            @click="showConfigDrawer = !showConfigDrawer"
          >
            <SlidersHorizontal :size="15" />
            <span>{{ showConfigDrawer ? '收起配置' : '调整配置 / 重新计算' }}</span>
            <ChevronUp v-if="showConfigDrawer" :size="14" />
            <ChevronDown v-else :size="14" />
          </button>
          <button
            type="button"
            class="btn btn-glass btn-sm quick-first-btn"
            :disabled="busy || !prediction.questions.length"
            @click="startSingle(prediction.id, prediction.questions[0]?.id)"
          >
            <Zap :size="15" />
            <span>从第 01 题开始单题模拟</span>
          </button>
          <RouterLink
            :to="comprehensiveLink"
            class="btn btn-ink btn-sm"
            data-action="start-comprehensive"
          >
            <span>基于简历开始综合面试</span>
            <ArrowRight :size="14" />
          </RouterLink>
        </div>
      </section>

      <!-- 配置表单区域（无押题时始终显示；有押题时可折叠展开） -->
      <transition name="drawer">
        <div
          v-show="!prediction || showConfigDrawer || !isResume"
          class="two-columns configure-layout"
          :class="{ 'embedded-drawer': isResume && prediction }"
        >
          <form class="plate config-form-panel" @submit.prevent="isResume ? predict() : startProject()">
            <div class="heading-row">
              <div class="panel-title-group">
                <h2>{{ isResume ? '押题规划设置' : '项目深挖设置' }}</h2>
                <span class="muted tiny">设置对齐的目标岗位与技术标准</span>
              </div>
              <PrismFacetTag :index="isResume ? 2 : 3">{{ isResume ? '简历押题' : '项目深挖' }}</PrismFacetTag>
            </div>

            <!-- 选择简历或项目 -->
            <div class="form-field">
              <label for="material-select">{{ isResume ? '选择匹配的简历' : '选择深挖的项目' }}</label>
              <div v-if="materials.length" class="select-wrapper">
                <select id="material-select" :aria-label="isResume ? '选择简历' : '选择项目'" v-model="selected" :disabled="busy">
                  <option v-for="m in materials" :key="m.id" :value="m.id">{{ m.name }}</option>
                </select>
              </div>
              <EmptyState
                v-else
                :title="isResume ? '还没有简历资料' : '还没有项目资料'"
                description="先添加真实经历，让问题更有针对性。"
              >
                <RouterLink :to="`/materials?kind=${isResume ? 'RESUME' : 'PROJECT'}`" class="btn btn-secondary">
                  {{ isResume ? '前往添加简历' : '前往添加项目' }}
                </RouterLink>
              </EmptyState>
              <div v-if="selectedMaterial" class="form-help">
                {{ selectedMaterial.documents.length }} 份附件 · 使用当前资料创建本场快照
              </div>
              <Notice v-if="truncated" kind="warning" message="所选资料中存在截断文档，模型仅能使用保留的文本。" />
            </div>

            <!-- 目标岗位 -->
            <div class="form-field">
              <label for="role-select">目标岗位</label>
              <div class="select-wrapper">
                <select id="role-select" v-model="selectedRole" :disabled="busy">
                  <option>大模型应用 / Agent 开发工程师</option>
                  <option>Java 后端工程师</option>
                  <option>自定义岗位</option>
                </select>
              </div>
            </div>

            <div v-if="selectedRole === '自定义岗位'" class="form-field">
              <label for="custom-role">输入自定义岗位名称</label>
              <input
                id="custom-role"
                v-model="customRole"
                placeholder="例如：搜索算法工程师 / 基础设施研发工程师"
                maxlength="120"
                required
                :disabled="busy"
              />
            </div>

            <!-- 职级与题量（项目深挖模式） -->
            <div v-if="!isResume" class="form-field">
              <label for="level">岗位级别</label>
              <div class="select-wrapper">
                <select id="level" v-model="level" :disabled="busy">
                  <option value="INTERN">实习生</option>
                  <option value="JUNIOR">初级工程师</option>
                  <option value="SENIOR">中高级工程师</option>
                </select>
              </div>
            </div>

            <div v-if="!isResume" class="form-field form-section">
              <label>主问题题量</label>
              <div class="segmented" role="group" aria-label="计划题量">
                <button
                  v-for="n in [3, 5, 8]"
                  :key="n"
                  type="button"
                  class="segment"
                  :class="{ active: plannedQuestionCount === n }"
                  :aria-pressed="plannedQuestionCount === n"
                  :disabled="busy"
                  @click="plannedQuestionCount = n"
                >
                  {{ n }} 题
                </button>
              </div>
              <p class="form-help">计划 {{ plannedQuestionCount }} 道主问题（追问另计），不限时，可随时结束并在复盘查看 7 维项目证据矩阵。</p>
            </div>

            <!-- JD 补充与技术栈 -->
            <div class="form-field form-section">
              <label for="jd">
                补充目标岗位 JD / 技术栈
                <span class="muted font-normal">（选填，帮助模型精准对齐）</span>
              </label>
              <div v-if="jds.length" class="select-wrapper jd-select-wrapper">
                <select v-model="jdId" aria-label="使用已保存的 JD" :disabled="busy">
                  <option value="">快速载入已保存的 JD 描述…</option>
                  <option v-for="item in jds" :key="item.id" :value="item.id">{{ item.name }}</option>
                </select>
              </div>
              <textarea
                id="jd"
                v-model="jd"
                maxlength="10000"
                rows="4"
                placeholder="粘贴目标职位的核心要求、加分项，或补充你希望重点被追问的技术方向（如：Redis 缓存一致性、Agent 多轮编排等）。"
                :disabled="busy"
              ></textarea>
              <p class="form-help">仅用于定制本次问题规划，真实模式下会作为上下文安全传递给大模型。</p>
            </div>

            <!-- 提交按钮 -->
            <button
              class="btn btn-ink submit-btn"
              type="submit"
              :disabled="busy || !ready"
            >
              <span v-if="busy" class="spinner"></span>
              <template v-else>
                <Sparkles v-if="isResume && !prediction" :size="18" />
                <RefreshCw v-else-if="isResume && prediction" :size="18" />
                <ArrowRight v-else :size="18" />
              </template>
              <span>
                {{
                  busy
                    ? isResume
                      ? '正在深度分析经历并定制 10 道押题…'
                      : '正在准备项目深挖面试…'
                    : isResume
                    ? prediction
                      ? '重新生成 10 道针对性押题'
                      : '生成 10 道针对性押题'
                    : '开始项目深挖'
                }}
              </span>
            </button>
            <RouterLink
              v-if="isResume && selected"
              :to="comprehensiveLink"
              class="btn btn-glass btn-wide secondary-submit-link"
              data-action="start-comprehensive-form"
            >
              <span>基于简历开始综合面试</span>
              <ArrowRight :size="16" />
            </RouterLink>
          </form>

          <!-- 右侧边栏指导卡片 -->
          <aside class="configure-aside">
            <div class="panel aside-card guidance-card">
              <div class="aside-icon-bubble">
                <component
                  :is="isResume ? FileText : Layers"
                  :size="26"
                />
              </div>
              <h3>{{ isResume ? '有据可依的面试推演' : '实战沉浸式练习' }}</h3>
              <p class="aside-desc">
                {{
                  isResume
                    ? '模型基于真实简历中的职责描述、技术选型与业务结果提炼问题，严格遵循“有依据可追问、无依据提示核验”的评估机制。'
                    : '模拟真实大厂技术面试节奏，面试官将围绕你的第一轮回答逐步深入追问，不给死板参考答案，助你练就临场反应。'
                }}
              </p>

              <div class="feature-checklist">
                <div class="feature-item">
                  <CircleCheck :size="16" class="feature-icon" />
                  <span>{{ isResume ? '10 道高价值大厂风格追问' : '每道核心问题支持 2 轮深度追问' }}</span>
                </div>
                <div class="feature-item">
                  <CircleCheck :size="16" class="feature-icon" />
                  <span>{{ isResume ? '配套简历依据、答题思路与可能追问' : '自动留痕作答记录，中断可随时无缝继续' }}</span>
                </div>
                <div class="feature-item">
                  <CircleCheck :size="16" class="feature-icon" />
                  <span>{{ isResume ? '支持单题独立开启专项模拟实战' : '结束后生成四维维度复盘与逐题建议' }}</span>
                </div>
              </div>
            </div>

            <div v-if="mode === 'project'" class="panel aside-card project-levels-card">
              <h3>三层递进拆解项目</h3>
              <div class="level-step">
                <span class="level-num">L1</span>
                <div>
                  <strong>背景与架构</strong>
                  <p class="tiny muted">业务起源、核心指标与个人实际负责范围</p>
                </div>
              </div>
              <div class="level-step">
                <span class="level-num">L2</span>
                <div>
                  <strong>核心实现与细节</strong>
                  <p class="tiny muted">数据流转、核心算法、状态机与异常容灾</p>
                </div>
              </div>
              <div class="level-step">
                <span class="level-num">L3</span>
                <div>
                  <strong>技术选型与权衡</strong>
                  <p class="tiny muted">极端流量场景、方案局限性与架构演进反思</p>
                </div>
              </div>
            </div>

            <div v-if="isResume && !prediction" class="panel aside-card coaching-mindset-card">
              <div class="card-tag">
                <Lightbulb :size="15" />
                <span>备战心法</span>
              </div>
              <h4>面试官究竟在问什么？</h4>
              <p class="tiny muted leading-relaxed">
                优秀的技术面试不是背诵八股文，而是通过真实工程决策、排障日志和方案权衡，证明项目由你亲自主导或深度参与。
              </p>
            </div>
          </aside>
        </div>
      </transition>

      <!-- 场景 B：已有押题结果时的工作台主体区域 -->
      <section v-if="isResume && prediction" class="prediction-workspace">
        <div class="workspace-grid">
          <!-- 左侧：10 道针对性押题流 (~67%) -->
          <div class="questions-stream">
            <div class="stream-header">
              <div class="stream-title-row">
                <h2>高优先级押题与追问演练</h2>
                <span class="badge badge-accent">共 10 道定制题目</span>
                <span v-if="prediction.mock" class="badge badge-orange">Mock 测试结果</span>
              </div>
              <div class="stream-actions">
                <button type="button" class="btn btn-ghost btn-sm" @click="expandAllQuestions">
                  <Minimize2 v-if="prediction.questions.every(q => expandedQuestions[q.id])" :size="14" />
                  <Maximize2 v-else :size="14" />
                  <span>{{ prediction.questions.every(q => expandedQuestions[q.id]) ? '全部收起' : '展开全部思路' }}</span>
                </button>
              </div>
            </div>

            <Notice
              v-if="prediction.contextTruncated"
              kind="warning"
              message="本次押题的简历上下文超过上限，模型已针对保留的核心部分进行提炼。"
            />

            <!-- 题目卡片列表 -->
            <div class="question-cards-list prediction-list">
              <article
                v-for="(q, i) in prediction.questions"
                :key="q.id"
                class="question-card"
                :class="{ 'is-expanded': expandedQuestions[q.id] }"
              >
                <!-- 卡片顶层：序号 + 题干 + 练习按钮 -->
                <header class="qcard-header">
                  <div class="qcard-main">
                    <span class="qcard-index">{{ String(i + 1).padStart(2, '0') }}</span>
                    <div class="qcard-question-box">
                      <h3 class="qcard-title">{{ q.question }}</h3>
                      <div class="qcard-tags">
                        <span class="badge" :class="q.priority === '高' ? 'badge-priority-high' : 'badge-priority-normal'">
                          {{ q.priority }}优先级
                        </span>
                        <span class="badge badge-knowledge">{{ q.knowledgePoint }}</span>
                      </div>
                    </div>
                  </div>
                  <div class="qcard-action">
                    <button
                      class="btn btn-ink btn-sm practice-btn"
                      :disabled="busy"
                      :data-start-single="q.id"
                      @click="startSingle(prediction.id, q.id)"
                    >
                      <span>开始单题模拟</span>
                      <ArrowRight :size="14" class="btn-arrow" />
                    </button>
                  </div>
                </header>

                <!-- 简历依据标签便签 -->
                <div class="qcard-evidence-bar">
                  <div class="evidence-pill">
                    <FileText :size="14" class="evidence-icon" />
                    <span class="evidence-label">简历依据：</span>
                    <span class="evidence-text">{{ q.evidence }}</span>
                  </div>
                </div>

                <!-- 答题思路与可能追问折叠面板 -->
                <div class="qcard-expandable">
                  <button
                    type="button"
                    class="expand-toggle-btn"
                    :aria-expanded="!!expandedQuestions[q.id]"
                    @click="toggleQuestion(q.id)"
                  >
                    <MessageCircle :size="15" />
                    <span>{{ expandedQuestions[q.id] ? '收起准备思路与追问' : '查看面试官思路与高频追问链条' }}</span>
                    <ChevronUp v-if="expandedQuestions[q.id]" :size="14" />
                    <ChevronDown v-else :size="14" />
                  </button>

                  <transition name="collapse">
                    <div v-show="expandedQuestions[q.id]" class="expandable-drawer">
                      <!-- 答题思路 -->
                      <div class="outline-section">
                        <div class="section-micro-heading">
                          <Lightbulb :size="15" class="micro-icon text-amber" />
                          <span>答题结构与核心思路</span>
                        </div>
                        <p class="outline-content">{{ q.answerOutline }}</p>
                      </div>

                      <!-- 连环追问链条 -->
                      <div v-if="q.followUps && q.followUps.length" class="followups-section">
                        <div class="section-micro-heading">
                          <Compass :size="15" class="micro-icon text-accent" />
                          <span>面试官可能的连环追问预演（{{ q.followUps.length }} 问）</span>
                        </div>
                        <div class="followup-bubbles">
                          <div
                            v-for="(follow, fi) in q.followUps"
                            :key="fi"
                            class="followup-item"
                          >
                            <span class="followup-step">追问 {{ fi + 1 }}</span>
                            <span class="followup-text">{{ follow }}</span>
                          </div>
                        </div>
                      </div>
                    </div>
                  </transition>
                </div>
              </article>
            </div>
          </div>

          <!-- 右侧：考官防御盾牌与备战建议 (~33%) -->
          <aside class="defense-sidebar">
            <!-- 考官视角的防虚报与薄弱点诊断卡片 -->
            <div v-if="prediction.risks && prediction.risks.length" class="panel defense-card">
              <header class="defense-card-header">
                <div class="defense-icon-wrap">
                  <ShieldAlert :size="22" />
                </div>
                <div>
                  <h3 class="defense-title">简历真实度防线诊断</h3>
                  <p class="tiny muted">面试官可能重点质疑或要求提供代码证明的薄弱点</p>
                </div>
              </header>

              <div class="defense-list">
                <div
                  v-for="(risk, ri) in (showAllRisks ? prediction.risks : prediction.risks.slice(0, 3))"
                  :key="ri"
                  class="risk-item-card"
                >
                  <div class="risk-badge-row">
                    <span class="risk-index-tag">防线 {{ ri + 1 }}</span>
                    <strong class="risk-title">{{ parseRisk(risk).tag }}</strong>
                  </div>
                  <p class="risk-description">{{ parseRisk(risk).desc }}</p>
                </div>
              </div>

              <button
                v-if="prediction.risks.length > 3"
                type="button"
                class="btn btn-ghost btn-sm toggle-risks-btn"
                @click="showAllRisks = !showAllRisks"
              >
                <span>{{ showAllRisks ? '收起部分防线' : `查看全部 ${prediction.risks.length} 项防线细节` }}</span>
                <ChevronUp v-if="showAllRisks" :size="14" />
                <ChevronDown v-else :size="14" />
              </button>
            </div>

            <!-- 考官考核维度卡片 -->
            <div class="panel coaching-tip-card">
              <div class="tip-header">
                <Sparkles :size="18" class="tip-icon" />
                <h4>如何通过这 10 道题立住人设？</h4>
              </div>
              <ul class="coaching-points">
                <li>
                  <strong>用时间序说清链路：</strong>
                  明确还原当时从“接到需求/发现故障”到“定位根因、编写方案、落地验证”的完整过程。
                </li>
                <li>
                  <strong>坦诚边界不心虚：</strong>
                  对于未亲手独立实现的技术点（如仅接入而非开发），主动界定职责，反显严谨可靠。
                </li>
                <li>
                  <strong>准备好脱敏日志或指标：</strong>
                  数字不是空喊的百分比，而是“日均请求量、降级阈值与缓存命中率”等真实指标。
                </li>
              </ul>
            </div>
          </aside>
        </div>
      </section>
    </div>
  </div>
</template>

<style scoped>
.configure-page { max-width: 1240px; }
.page-heading {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-end;
  gap: 12px 20px;
  margin-bottom: 24px;
}
.page-heading h1 { font-size: 28px; letter-spacing: -0.02em; }
.focus-pill {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 14px;
  border-radius: 99px;
  font-size: 13px;
  font-weight: 550;
  color: var(--ink);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.92), rgba(244, 248, 251, 0.68));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px var(--line), 0 6px 14px -10px rgba(30, 52, 72, 0.35);
}

/* 顶置画像卡（棱面玻璃大卡） */
.profile-hero-card {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 18px 24px;
  padding: 22px 26px;
  margin-bottom: 22px;
  border-radius: var(--r);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.9), rgba(252, 254, 255, 0.66));
  box-shadow:
    inset 0 1px 0 #fff,
    inset 0 0 0 1px rgba(255, 255, 255, 0.6),
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 22px 44px -22px rgba(30, 52, 72, 0.25);
  backdrop-filter: blur(22px) saturate(1.3);
}
.hero-left,
.resume-headline,
.hero-actions,
.stream-title-row,
.qcard-tags,
.qcard-header,
.qcard-main,
.qcard-action,
.tip-header,
.defense-card-header {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}
.hero-left { gap: 16px; flex: 1; min-width: 240px; }
.resume-avatar {
  width: 54px;
  height: 54px;
  flex: none;
  border-radius: 16px;
  display: grid;
  place-items: center;
  color: #fff;
  background: linear-gradient(155deg, #3c6e91, #1b3648 65%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.35), 0 8px 18px -8px rgba(20, 35, 50, 0.5);
}
.resume-info { min-width: 0; }
.resume-name { font-size: 19px; color: var(--ink); }
.resume-subtext { font-size: 13px; color: var(--ink-2); margin-top: 4px; }
.role-badge,
.status-badge {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 10px;
  border-radius: 99px;
  font-size: 12px;
  font-weight: 550;
}
.role-badge { background: rgba(38, 60, 80, 0.08); color: var(--ink-2); }
.status-badge.badge-ready { background: var(--success-soft); color: var(--success); }
.status-badge.badge-mock { background: var(--warning-soft); color: var(--warning); }

/* 配置表单与右侧指导栏（棱面玻璃板） */
.embedded-drawer { margin-bottom: 24px; }
.config-form-panel {
  padding: 26px 28px;
  border: 0;
  border-radius: var(--r);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.88), rgba(252, 254, 255, 0.64));
  box-shadow:
    inset 0 1px 0 #fff,
    inset 0 0 0 1px rgba(255, 255, 255, 0.6),
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 22px 44px -22px rgba(30, 52, 72, 0.24);
  backdrop-filter: blur(22px) saturate(1.3);
}
.config-form-panel .heading-row {
  padding-bottom: 14px;
  border-bottom: 1px solid var(--line);
  margin-bottom: 20px;
}
.panel-title-group { display: flex; flex-direction: column; align-items: flex-start; gap: 2px; }
.panel-title-group h2 { font-size: 19px; color: var(--ink); }
.badge-accent { background: var(--accent-soft); color: var(--accent-ink); }
.form-field { margin-bottom: 18px; }
.form-grid { gap: 18px; }
.form-section { margin-top: 18px; padding-top: 18px; border-top: 1px solid var(--line); }
.jd-select-wrapper { margin-bottom: 10px; }
.submit-btn { width: 100%; min-height: 48px; margin-top: 8px; border-radius: 15px; font-size: 15px; }
.secondary-submit-link { margin-top: 10px; min-height: 44px; border-radius: 14px; }

.aside-card {
  padding: 22px 24px;
  border: 0;
  border-radius: var(--r);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.86), rgba(252, 254, 255, 0.62));
  box-shadow:
    inset 0 1px 0 #fff,
    inset 0 0 0 1px rgba(255, 255, 255, 0.6),
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 18px 36px -22px rgba(30, 52, 72, 0.22);
  backdrop-filter: blur(20px) saturate(1.25);
}
.aside-icon-bubble {
  width: 44px;
  height: 44px;
  border-radius: 13px;
  display: grid;
  place-items: center;
  color: var(--ink);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(226, 236, 245, 0.72));
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px var(--line);
  margin-bottom: 14px;
}
.aside-card h3 { font-size: 17px; color: var(--ink); }
.aside-card h4 { font-size: 14.5px; color: var(--ink); margin: 8px 0 6px; }
.aside-desc { margin-top: 8px; font-size: 13.5px; line-height: 1.7; color: var(--ink-2); }
.feature-checklist { display: flex; flex-direction: column; gap: 11px; margin-top: 16px; }
.feature-item { display: flex; align-items: flex-start; gap: 9px; font-size: 13.5px; line-height: 1.6; color: var(--ink-2); }
.feature-icon { color: var(--f2); margin-top: 3px; flex: none; }
.level-step { display: flex; align-items: flex-start; gap: 12px; margin-top: 14px; }
.level-num {
  flex: none;
  padding: 2px 8px;
  border-radius: 8px;
  font: 600 12px / 1.6 var(--mono);
  color: var(--ink);
  background: rgba(38, 60, 80, 0.08);
}
.card-tag {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  font-weight: 550;
  color: var(--warning);
}

/* 押题成果工作台 */
.prediction-workspace { margin-top: 26px; }
.workspace-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.9fr) minmax(280px, 1fr);
  gap: 24px;
  align-items: start;
}
.stream-header {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 16px;
  margin-bottom: 14px;
}
.stream-title-row h2 { font-size: 19px; color: var(--ink); }
.question-cards-list { display: grid; gap: 14px; }
.question-card {
  padding: 20px 22px;
  border-radius: 20px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.9), rgba(252, 254, 255, 0.66));
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.07),
    0 14px 30px -22px rgba(30, 52, 72, 0.24);
  backdrop-filter: blur(18px) saturate(1.2);
  transition: box-shadow 0.2s var(--ease-ui), transform 0.2s var(--ease-ui);
}
.question-card:hover {
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.13),
    0 18px 36px -22px rgba(30, 52, 72, 0.3);
}
.qcard-header { align-items: flex-start; flex-wrap: nowrap; justify-content: space-between; gap: 14px; }
.qcard-main { align-items: flex-start; flex-wrap: nowrap; gap: 14px; min-width: 0; flex: 1; }
.qcard-index {
  flex: none;
  min-width: 30px;
  height: 30px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  font: 600 12.5px var(--mono);
  color: var(--ink);
  background: rgba(38, 60, 80, 0.07);
}
.qcard-question-box { min-width: 0; }
.qcard-title { font-size: 15.5px; line-height: 1.6; color: var(--ink); }
.qcard-tags { margin-top: 10px; gap: 7px; }
.qcard-tags .badge { font-size: 12px; }
.badge-priority-high { background: rgba(213, 56, 47, 0.11); color: #b82921; }
.badge-priority-normal { background: rgba(38, 60, 80, 0.08); color: var(--ink-2); }
.badge-knowledge { background: rgba(70, 163, 228, 0.12); color: var(--accent-ink); }
.qcard-action { flex-shrink: 0; }
.practice-btn { white-space: nowrap; }
.qcard-evidence-bar { margin-top: 14px; }
.evidence-pill {
  display: flex;
  align-items: baseline;
  gap: 6px;
  padding: 9px 13px;
  border-radius: 12px;
  font-size: 13px;
  line-height: 1.6;
  color: var(--ink-2);
  background: rgba(244, 248, 251, 0.78);
  border: 1px solid var(--line);
}
.evidence-label { flex-shrink: 0; font-weight: 550; color: var(--ink); }
.evidence-icon { align-self: center; color: var(--ink-3); flex: none; }
.qcard-expandable { margin-top: 10px; }
.expand-toggle-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 36px;
  padding: 0 12px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--accent-ink);
  font-size: 13px;
  font-weight: 550;
  transition: background 0.15s;
}
.expand-toggle-btn:hover { background: rgba(70, 163, 228, 0.1); }
.expandable-drawer {
  padding: 16px 18px;
  margin-top: 8px;
  border-radius: 14px;
  background: rgba(244, 248, 251, 0.85);
  border: 1px solid var(--line);
}
.section-micro-heading {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
  margin: 0 0 8px;
}
.followups-section { margin-top: 14px; padding-top: 14px; border-top: 1px solid var(--line); }
.outline-content { font-size: 14px; line-height: 1.75; color: var(--ink-2); white-space: pre-wrap; }
.followup-bubbles { display: grid; gap: 9px; margin-top: 8px; }
.followup-item {
  display: flex;
  align-items: baseline;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 11px;
  font-size: 13.5px;
  line-height: 1.65;
  color: var(--ink-2);
  background: rgba(255, 255, 255, 0.78);
  border: 1px solid var(--line);
}
.followup-step {
  flex: none;
  font: 600 12px var(--mono);
  color: var(--accent-ink);
  background: var(--accent-soft);
  padding: 2px 7px;
  border-radius: 6px;
}

/* 右侧防线诊断玻璃舱 */
.defense-sidebar { display: flex; flex-direction: column; gap: 18px; position: sticky; top: 88px; }
.defense-card,
.coaching-tip-card {
  padding: 22px 24px;
  border: 0;
  border-radius: var(--r);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.88), rgba(252, 254, 255, 0.64));
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 18px 36px -22px rgba(30, 52, 72, 0.24);
  backdrop-filter: blur(20px) saturate(1.25);
}
.defense-card-header { align-items: flex-start; flex-wrap: nowrap; gap: 12px; }
.defense-icon-wrap {
  width: 40px;
  height: 40px;
  flex: none;
  border-radius: 12px;
  display: grid;
  place-items: center;
  color: var(--warning);
  background: var(--warning-soft);
}
.tip-icon { color: var(--f3); }
.defense-title { font-size: 15.5px; color: var(--ink); }
.defense-list { margin-top: 16px; display: flex; flex-direction: column; gap: 11px; }
.risk-item-card {
  padding: 13px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid var(--line);
}
.risk-badge-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; }
.risk-title { font-size: 13.5px; color: var(--ink); }
.risk-description { font-size: 13px; line-height: 1.65; color: var(--ink-2); margin-top: 6px; }
.risk-index-tag {
  font: 600 11.5px var(--mono);
  padding: 2px 7px;
  border-radius: 6px;
  color: var(--warning);
  background: var(--warning-soft);
}
.toggle-risks-btn { margin-top: 12px; width: 100%; }
.coaching-tip-card h4 { font-size: 15px; color: var(--ink); }
.coaching-points { padding-left: 18px; font-size: 13.5px; line-height: 1.75; color: var(--ink-2); margin: 12px 0 0; }
.coaching-points li { margin-top: 9px; }
.coaching-points strong { color: var(--ink); }
.text-amber { color: var(--warning); }
.text-accent { color: var(--accent); }

/* 折叠过渡动效 */
.drawer-enter-active, .drawer-leave-active,
.collapse-enter-active, .collapse-leave-active {
  transition: opacity 0.22s var(--ease-ui), transform 0.22s var(--ease-ui);
}
.drawer-enter-from, .drawer-leave-to,
.collapse-enter-from, .collapse-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

@media (max-width: 1000px) {
  .workspace-grid { grid-template-columns: 1fr; }
  .defense-sidebar { position: static; }
}
@media (max-width: 600px) {
  .profile-hero-card { padding: 18px; }
  .qcard-header { flex-wrap: wrap; }
  .page-heading h1 { font-size: 23px; }
  .qcard-action { margin-left: 44px; }
  .config-form-panel { padding: 20px 18px; }
  .expand-toggle-btn { min-height: 44px; }
}
</style>
