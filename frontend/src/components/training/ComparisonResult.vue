<script setup lang="ts">
import { computed } from 'vue'
import { CircleCheck, Lightbulb } from 'lucide-vue-next'
const props = defineProps<{ result: Record<string, any>; before?: string; after?: string }>()
const result = computed(() => props.result.comparison || props.result)
const suggestions = computed<string[]>(() => [...new Set<string>([
  ...(result.value.newIssues || []).map((issue: { description: string }) => issue.description),
  ...(result.value.remaining || []).map((issue: { description: string }) => issue.description),
  ...(result.value.suggestions || []),
])].slice(0, 2))
</script>

<template>
  <div class="training-flow instant-feedback">
    <div v-if="before !== undefined && after !== undefined" class="training-compare-grid answer-comparison">
      <section><h3>上轮回答</h3><pre>{{ before }}</pre></section>
      <section><h3>本次回答</h3><pre>{{ after }}</pre></section>
    </div>
    <section class="feedback-fixed">
      <h3><CircleCheck :size="18" aria-hidden="true" />这次补齐了什么</h3>
      <p v-for="(issue, i) in result.fixed" :key="i">{{ issue.description }}</p>
      <p v-if="!result.fixed?.length" class="muted">本次对比尚未确认新增补齐的关键点。</p>
    </section>
    <section v-if="suggestions.length">
      <h3><Lightbulb :size="18" aria-hidden="true" />仍可精进</h3>
      <p v-for="tip in suggestions" :key="tip">{{ tip }}</p>
    </section>
  </div>
</template>

<style scoped>
.instant-feedback {
  gap: 18px;
}
.instant-feedback h3 {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  font-size: 14.5px;
  color: var(--ink);
}
.instant-feedback h3 svg {
  flex-shrink: 0;
}
.feedback-fixed,
.instant-feedback > section {
  padding: 16px 18px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(30, 52, 72, 0.06);
}
.feedback-fixed {
  background: linear-gradient(180deg, rgba(11, 138, 112, 0.09), rgba(255, 255, 255, 0.78));
  border-color: rgba(11, 138, 112, 0.2);
}
.feedback-fixed h3 {
  color: var(--success);
}
.instant-feedback p {
  font-size: 14.5px;
  line-height: 1.78;
  max-width: 72ch;
}
.instant-feedback p + p {
  margin-top: 8px;
}
.answer-comparison {
  gap: 14px;
}
.answer-comparison section {
  min-width: 0;
  padding: 18px 20px;
  border-radius: 18px;
  background: linear-gradient(180deg, rgba(237, 242, 245, 0.9), rgba(244, 247, 249, 0.85));
  box-shadow: inset 0 1px 3px rgba(30, 50, 70, 0.08);
  border: 1px solid rgba(30, 52, 72, 0.06);
}
.answer-comparison section:last-child {
  background: linear-gradient(180deg, rgba(70, 163, 228, 0.12), rgba(255, 255, 255, 0.82));
  border-color: rgba(70, 163, 228, 0.26);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.8), 0 8px 20px -16px rgba(30, 52, 72, 0.22);
  color: var(--ink);
}
.answer-comparison section:last-child h3 {
  color: var(--accent-ink);
}
.answer-comparison pre {
  max-height: 260px;
  overflow: auto;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  font: inherit;
  font-size: 14px;
  line-height: 1.85;
  color: var(--ink-2);
}
.answer-comparison section:last-child pre {
  color: var(--ink);
}
</style>
