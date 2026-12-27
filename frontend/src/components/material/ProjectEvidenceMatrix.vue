<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { training, writeTraining, ApiError } from '../../api/training'
import ModelRecovery from '../training/ModelRecovery.vue'
import Notice from '../common/Notice.vue'
import type { ProjectEvidenceMatrix, ProjectGapPractice, ProjectCheckpointId } from '../../project-evidence'

const props = defineProps<{ matrix: ProjectEvidenceMatrix; sourceKind: 'SESSION' | 'V3'; sourceId: string }>()
const router = useRouter(), gaps = ref<ProjectGapPractice[]>([]), busy = ref(''), error = ref(''), recovery = ref<ApiError | null>(null)
const base = computed(() => `/api/project-evidence/${encodeURIComponent(props.sourceKind)}/${encodeURIComponent(props.sourceId)}/gaps`)
const labels = { CLEAR: '已讲清', PARTIAL: '待补强', UNCOVERED: '未覆盖' }
const statusDots = { CLEAR: 'var(--f2)', PARTIAL: 'var(--f1)', UNCOVERED: '#93a2af' }
const gapLabels: Record<string, string> = { RUNNING: '补练问题生成中', FAILED: '补练问题生成失败', INTERRUPTED: '补练问题生成中断' }
let readGeneration = 0
function gap(id: ProjectCheckpointId) { return gaps.value.find(item => item.checkpointId === id) }
function pending(item?: ProjectGapPractice) { return !!item && item.status !== 'READY' }
function showRecovery(item?: ProjectGapPractice) {
  if (item?.operationId) recovery.value = Object.assign(new ApiError(gapLabels[item.status] || '请查看已保存的操作'), { operationId: item.operationId })
}
async function load() {
  const generation = ++readGeneration
  try {
    const result = await training<{ items: ProjectGapPractice[] }>(base.value)
    if (generation !== readGeneration) return
    gaps.value = result.items || []
  } catch (e) { if (generation === readGeneration) error.value = e instanceof Error ? e.message : '补练记录暂时无法读取，原矩阵仍可查看。' }
}
async function create(checkpointId: ProjectCheckpointId) {
  if (busy.value) return
  busy.value = checkpointId; error.value = ''; recovery.value = null
  try {
    const saved = await writeTraining<ProjectGapPractice>(`${base.value}/${checkpointId}`, {})
    gaps.value = [...gaps.value.filter(item => item.checkpointId !== checkpointId), saved]
    if (saved.status === 'READY' && saved.caseId) await router.push(`/practice/${encodeURIComponent(saved.caseId)}`)
    else showRecovery(saved)
  } catch (e) {
    error.value = e instanceof Error ? e.message : '补练尚未完成，原报告保持。'
    recovery.value = e instanceof ApiError ? e : null
    await load()
  } finally { busy.value = '' }
}
async function recovered() { recovery.value = null; error.value = ''; await load() }
watch(() => [props.sourceKind, props.sourceId], () => { gaps.value = []; recovery.value = null; error.value = ''; void load() }, { immediate: true })
</script>

<template>
  <section class="project-evidence" aria-labelledby="project-evidence-title">
    <header class="project-evidence-heading">
      <div class="project-evidence-heading-main">
        <h2 id="project-evidence-title">项目证据覆盖与缺口</h2>
        <span class="project-evidence-project"><strong>{{ matrix.project.name }}</strong> · 本场主项目</span>
      </div>
      <p class="fine">{{ matrix.notice || '仅反映本场已提交文字；未覆盖不代表能力不足，已讲清不等于外部真实性认证。' }}</p>
    </header>
    <div class="project-evidence-grid">
      <article
        v-for="item in matrix.items"
        :key="item.checkpointId"
        class="plate project-evidence-item"
        :data-checkpoint="item.checkpointId"
        :data-status="item.status"
      >
        <div class="project-evidence-title">
          <i class="pe-dot" :style="{ background: statusDots[item.status] }" aria-hidden="true" />
          <h3>{{ item.title }}</h3>
          <span
            class="badge"
            :class="{
              'badge-orange': item.status === 'PARTIAL',
              'badge-gray': item.status === 'UNCOVERED',
            }"
          >{{ labels[item.status] }}</span>
        </div>
        <div class="project-evidence-body">
          <p class="pe-reason">{{ item.reason }}</p>
          <details v-if="item.evidence.length" class="project-evidence-quotes">
            <summary>查看本场问答证据（{{ item.evidence.length }} 条）</summary>
            <div v-for="(quote, index) in item.evidence" :key="`${quote.questionMessageId}-${quote.answerMessageId}-${index}`" class="pe-quote-item">
              <p><strong>面试官：</strong>{{ quote.questionQuote }}</p>
              <blockquote><strong>你的原答：</strong>{{ quote.answerQuote }}</blockquote>
            </div>
          </details>
          <p v-else class="tiny muted pe-empty">尚无本项已提交回答证据；未问或未答都不记为能力不足。</p>
        </div>
        <div v-if="item.status !== 'CLEAR'" class="project-evidence-actions">
          <template v-if="gap(item.checkpointId)?.status === 'READY' && gap(item.checkpointId)?.caseId">
            <RouterLink :to="`/practice/${encodeURIComponent(gap(item.checkpointId)!.caseId!)}`" class="btn btn-glass btn-sm" :data-gap-continue="item.checkpointId">继续定向补练</RouterLink>
            <RouterLink v-if="gap(item.checkpointId)?.latestAttempt" :to="{ path: `/practice/${encodeURIComponent(gap(item.checkpointId)!.caseId!)}`, query: { attemptId: gap(item.checkpointId)!.latestAttempt!.id } }" class="text-link" :data-gap-result="item.checkpointId">查看补练结果</RouterLink>
          </template>
          <template v-else-if="pending(gap(item.checkpointId))">
            <span role="status" class="tiny muted">{{ gapLabels[gap(item.checkpointId)!.status] || '补练尚未就绪' }}</span>
            <button type="button" class="btn btn-glass btn-sm" @click="showRecovery(gap(item.checkpointId))">查看已保存的操作</button>
          </template>
          <button v-else type="button" class="btn btn-glass btn-sm" :disabled="!!busy" :data-gap-create="item.checkpointId" @click="create(item.checkpointId)">{{ busy === item.checkpointId ? '正在生成定向问题…' : '定向补练' }}</button>
        </div>
      </article>
    </div>
    <p class="tiny muted pe-footnote">补练会结合本场主项目生成一道新问题，继续使用单题练习；补练结果单独保存，原矩阵保持本场记录。</p>
    <Notice :message="error" kind="error" />
    <button v-if="error" type="button" class="btn btn-glass btn-sm" @click="recovered">重新读取补练记录</button>
    <ModelRecovery :error="recovery" @recovered="recovered" />
  </section>
</template>

<style scoped>
.project-evidence {
  margin: 0;
  min-width: 0;
}
.project-evidence-heading {
  display: grid;
  gap: 6px;
  margin-bottom: 14px;
}
.project-evidence-heading-main {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 8px 14px;
}
.project-evidence-heading h2 {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
}
.project-evidence-project {
  font-size: 13px;
  color: var(--ink-2);
}
.project-evidence-grid {
  display: grid;
  gap: 10px;
  margin-bottom: 12px;
}
.project-evidence-item {
  display: grid;
  grid-template-columns: minmax(170px, 0.85fr) minmax(0, 1.9fr) auto;
  align-items: start;
  gap: 12px 20px;
  padding: 15px 18px;
  border-radius: 16px;
  transition: box-shadow 0.2s ease, transform 0.2s ease;
}
.project-evidence-item:hover {
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.1),
    0 14px 26px -18px rgba(30, 52, 72, 0.34);
}
.project-evidence-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  min-width: 0;
}
.pe-dot {
  width: 9px;
  height: 9px;
  flex: none;
  border-radius: 50%;
  box-shadow: 0 0 0 3px rgba(255, 255, 255, 0.72);
}
.project-evidence-title h3 {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink);
}
.project-evidence-body {
  min-width: 0;
  display: grid;
  gap: 8px;
}
.pe-reason {
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--ink-2);
  margin: 0;
}
.pe-empty {
  margin: 0;
}
.project-evidence-quotes summary {
  color: var(--accent-ink);
  font-size: 12.5px;
  font-weight: 500;
  cursor: pointer;
  min-height: 28px;
  display: inline-flex;
  align-items: center;
}
.pe-quote-item {
  margin-top: 10px;
  padding: 10px 12px;
  border-radius: 12px;
  background: rgba(38, 60, 80, 0.045);
}
.pe-quote-item p,
.pe-quote-item blockquote {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.pe-quote-item blockquote {
  margin-top: 8px;
  padding-left: 12px;
  border-left: 2px solid rgba(30, 52, 72, 0.2);
  color: var(--ink);
}
.project-evidence-actions {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 6px;
  min-width: 112px;
}
.project-evidence-actions .btn {
  font-size: 12.5px;
  height: 34px;
  padding: 0 12px;
  white-space: nowrap;
}
.pe-footnote {
  margin: 0;
}
@media (max-width: 900px) {
  .project-evidence-item {
    grid-template-columns: minmax(0, 1fr);
    gap: 10px;
    padding: 14px 16px;
  }
  .project-evidence-actions {
    flex-direction: row;
    flex-wrap: wrap;
    align-items: center;
    min-width: 0;
  }
  .project-evidence-actions .btn {
    min-height: 44px;
  }
}
</style>
