<script setup lang="ts">
import { ChevronRight, ShieldCheck } from 'lucide-vue-next'

export interface Snapshot {
  id: string
  text: string
  purpose: string
  truncated?: boolean
  originalStart?: number
  originalEnd?: number
}
export interface Manifest {
  manifestId: string
  manifestHash: string
  snapshots: Snapshot[]
  modelInput?: {
    trainingEvents?: {
      id: string
      findings: { id: string; text: string; status: string }[]
    }[]
  }
}
defineProps<{ manifest: Manifest }>()

const purposeLabels: Record<string, string> = {
  JD: '岗位描述',
  MATERIAL: '资料原文',
  USER_ASSERTION: '本人补充',
}
const purposeFacet: Record<string, number> = {
  JD: 4,
  MATERIAL: 3,
  USER_ASSERTION: 2,
}
const findingLabels: Record<string, string> = {
  SUPPORTED: '当前有局部支持',
  GAP: '练习有缺口',
  UNVERIFIED: '尚未验证',
}
const findingBadgeClass: Record<string, string> = {
  SUPPORTED: '',
  GAP: 'badge-orange',
  UNVERIFIED: 'badge-gray',
}
</script>

<template>
  <section class="plate input-preview training-preview" aria-label="本次将发送的文本">
    <div class="input-preview-head">
      <div class="input-preview-title">
        <ShieldCheck :size="17" class="preview-icon" aria-hidden="true" />
        <h2>本次将发送的文本</h2>
      </div>
      <span class="mono preview-hash" :title="manifest.manifestHash">{{ manifest.snapshots.length }} 份快照</span>
    </div>
    <p class="tiny muted preview-desc">只有下列快照和选中的训练观察会进入本次任务。来源改变后需重新预览；点击下一步才会调用模型服务。</p>

    <details v-for="s in manifest.snapshots" :key="s.id" class="preview-disclosure">
      <summary>
        <ChevronRight :size="15" class="disclosure-chevron" aria-hidden="true" />
        <span class="preview-facet-dot" :style="{ background: `var(--f${purposeFacet[s.purpose] ?? 3})` }" aria-hidden="true" />
        <span class="disclosure-label">{{ purposeLabels[s.purpose] || '来源快照' }}</span>
        <span class="mono disclosure-meta">{{ s.text.length }} 字符</span>
        <span class="badge" :class="s.truncated ? 'badge-orange' : 'badge-gray'">
          {{ s.truncated ? '不完整片段' : '完整快照' }}
        </span>
      </summary>
      <div class="preview-paper">
        <pre>{{ s.text }}</pre>
        <p v-if="s.truncated" class="tiny muted preview-warning">片段不代表完整材料，不能据此断言资料没有提及某项。</p>
      </div>
    </details>

    <details v-for="event in manifest.modelInput?.trainingEvents" :key="event.id" class="preview-disclosure">
      <summary>
        <ChevronRight :size="15" class="disclosure-chevron" aria-hidden="true" />
        <span class="preview-facet-dot" style="background: var(--f1)" aria-hidden="true" />
        <span class="disclosure-label">已确认训练观察</span>
        <span class="mono disclosure-meta">{{ event.findings.length }} 条</span>
      </summary>
      <div class="preview-findings">
        <p v-for="f in event.findings" :key="f.id" class="finding-row">
          <span class="finding-text">{{ f.text }}</span>
          <span class="badge" :class="findingBadgeClass[f.status] || 'badge-gray'">{{ findingLabels[f.status] || f.status }}</span>
        </p>
      </div>
    </details>
  </section>
</template>

<style scoped>
.input-preview.training-preview {
  border-top: 0;
  padding: 20px 22px;
  border-radius: 20px;
}
.input-preview-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 6px;
}
.input-preview-title {
  display: flex;
  align-items: center;
  gap: 8px;
}
.preview-icon {
  color: var(--accent-ink);
}
.input-preview-title h2 {
  font-size: 15.5px;
  color: var(--ink);
}
.preview-hash {
  font-size: 12px;
  color: var(--ink-3);
  padding: 2px 9px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.06);
}
.preview-desc {
  margin-bottom: 14px;
  max-width: 72ch;
}

.preview-disclosure {
  margin-block: 10px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(30, 52, 72, 0.08);
  padding: 10px 14px;
}
.preview-disclosure:last-child {
  margin-bottom: 0;
}
.preview-disclosure summary {
  list-style: none;
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  min-height: 32px;
  font-size: 13.5px;
  font-weight: 550;
  color: var(--ink);
}
.preview-disclosure summary::-webkit-details-marker {
  display: none;
}
.disclosure-chevron {
  color: var(--ink-3);
  transition: transform 0.16s var(--ease-ui);
}
.preview-disclosure[open] .disclosure-chevron {
  transform: rotate(90deg);
}
.preview-facet-dot {
  width: 8px;
  height: 8px;
  flex: none;
  display: inline-block;
  clip-path: polygon(50% 0, 100% 38%, 81% 100%, 19% 100%, 0 38%);
}
.disclosure-label {
  color: var(--ink);
}
.disclosure-meta {
  margin-left: auto;
  font-size: 12px;
  font-weight: 400;
  color: var(--ink-3);
}

.preview-paper {
  margin-top: 10px;
  padding: 14px 16px;
  border-radius: 10px;
  background: linear-gradient(125deg, #ffffff, #f7fafc);
  border: 1px solid rgba(30, 52, 72, 0.07);
}
.input-preview.training-preview .preview-paper pre {
  max-height: 420px;
  overflow: auto;
  padding: 0;
  background: transparent;
  border-radius: 0;
  font-size: 13px;
  line-height: 1.8;
  max-width: 72ch;
  color: var(--ink-2);
}
.preview-warning {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
  color: var(--warning);
}

.preview-findings {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.finding-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13.5px;
  color: var(--ink-2);
}
.finding-text {
  flex: 1 1 200px;
  min-width: 0;
}

@media (max-width: 600px) {
  .input-preview.training-preview {
    padding: 16px;
  }
  .preview-disclosure summary {
    min-height: 44px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .disclosure-chevron {
    transition: none;
  }
}
</style>
