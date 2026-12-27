<script setup lang="ts">
import { computed } from 'vue'
import type { InterviewRecord } from '../../interview-records'

const props = defineProps<{
  records: InterviewRecord[]
}>()

function localDayKey(date: Date) {
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

const totalCount = computed(() => props.records.length)
const doneCount = computed(() => props.records.filter(r => r.done).length)
const activeCount = computed(() => props.records.filter(r => !r.done).length)
const completionRate = computed(() => (totalCount.value ? Math.round((doneCount.value / totalCount.value) * 100) : 0))

const knownAnswers = computed(() => props.records.filter(r => r.answerCount !== undefined))
const totalAnswers = computed(() => {
  if (!knownAnswers.value.length) return props.records.length ? '未提供' : 0
  return knownAnswers.value.reduce((sum, r) => sum + (r.answerCount ?? 0), 0)
})

const modeColors = ['var(--f3)', 'var(--f2)', 'var(--f4)', 'var(--f1)', 'var(--f0)']
const modeDistribution = computed(() => {
  const counts = new Map<string, number>()
  for (const r of props.records) {
    const label = r.modeLabel || '其他'
    counts.set(label, (counts.get(label) ?? 0) + 1)
  }
  return Array.from(counts.entries())
    .sort((a, b) => b[1] - a[1])
    .map(([label, count], idx) => ({
      label,
      count,
      percent: totalCount.value ? Math.round((count / totalCount.value) * 100) : 0,
      color: modeColors[idx % modeColors.length],
    }))
})

const recent14Days = computed(() => {
  const now = new Date()
  const buckets = new Map<string, number>()
  for (const r of props.records) {
    const ts = Date.parse(r.createdAt)
    if (Number.isNaN(ts)) continue
    const key = localDayKey(new Date(ts))
    buckets.set(key, (buckets.get(key) ?? 0) + 1)
  }
  const days: { key: string; shortLabel: string; fullLabel: string; count: number; isToday: boolean }[] = []
  for (let i = 13; i >= 0; i--) {
    const d = new Date(now.getFullYear(), now.getMonth(), now.getDate() - i)
    const key = localDayKey(d)
    days.push({
      key,
      shortLabel: `${d.getMonth() + 1}/${d.getDate()}`,
      fullLabel: `${d.getMonth() + 1}月${d.getDate()}日`,
      count: buckets.get(key) ?? 0,
      isToday: i === 0,
    })
  }
  const max = Math.max(1, ...days.map(d => d.count))
  const activeDays = days.filter(d => d.count > 0).length
  const totalInWindow = days.reduce((sum, d) => sum + d.count, 0)
  return {
    days: days.map(d => ({ ...d, heightPct: d.count > 0 ? Math.max(18, Math.round((d.count / max) * 100)) : 8 })),
    activeDays,
    totalInWindow,
  }
})
</script>

<template>
  <section class="history-overview" aria-label="历史练习态势仪表盘">
    <div class="plate ov-card ov-summary">
      <div class="ov-head">
        <h2>练习态势</h2>
        <span class="ov-sub">基于全部本地真实记录汇总</span>
      </div>

      <dl class="ov-metrics">
        <div class="ov-metric">
          <dt>总场次</dt>
          <dd class="num">{{ totalCount }}</dd>
          <span class="ov-hint">待继续 {{ activeCount }}</span>
        </div>
        <div class="ov-metric">
          <dt>已完成</dt>
          <dd class="num">{{ doneCount }}</dd>
          <span class="ov-hint">完结率 {{ completionRate }}%</span>
        </div>
        <div class="ov-metric">
          <dt>累计回答</dt>
          <dd class="num">{{ totalAnswers }}</dd>
          <span class="ov-hint">{{ knownAnswers.length }} 场含统计</span>
        </div>
        <div class="ov-metric">
          <dt>近 14 天活跃</dt>
          <dd class="num">{{ recent14Days.activeDays }} 天</dd>
          <span class="ov-hint">共 {{ recent14Days.totalInWindow }} 场</span>
        </div>
      </dl>

      <div v-if="modeDistribution.length" class="ov-modes">
        <div class="ov-mode-head">
          <span>练习模式分布</span>
          <span class="mono">{{ modeDistribution.length }} 类模式</span>
        </div>
        <div class="ov-stacked-bar" aria-hidden="true">
          <span
            v-for="item in modeDistribution"
            :key="item.label"
            class="ov-stacked-seg"
            :style="{ flex: `${item.count} 0 0`, background: item.color }"
          />
        </div>
        <ul class="ov-mode-legend">
          <li v-for="item in modeDistribution" :key="item.label">
            <i class="ov-dot" :style="{ background: item.color }" aria-hidden="true" />
            <span class="ov-mode-name">{{ item.label }}</span>
            <span class="num ov-mode-val">{{ item.count }} 场 ({{ item.percent }}%)</span>
          </li>
        </ul>
      </div>
    </div>

    <div class="plate ov-card ov-trend">
      <div class="ov-head">
        <h2>近 14 天练习节奏</h2>
        <span class="mono ov-sub">{{ recent14Days.totalInWindow }} 场 / 14 天</span>
      </div>

      <div class="ov-bars" role="img" :aria-label="`近 14 天共练习 ${recent14Days.totalInWindow} 场，活跃 ${recent14Days.activeDays} 天`">
        <div
          v-for="(day, idx) in recent14Days.days"
          :key="day.key"
          class="ov-bar-col"
          :class="{ today: day.isToday, has: day.count > 0 }"
          :title="`${day.fullLabel}：${day.count} 场`"
        >
          <span class="ov-bar-count num" :class="{ empty: day.count === 0 }">{{ day.count || '' }}</span>
          <div class="ov-bar-track">
            <span class="ov-bar-fill" :style="{ height: `${day.heightPct}%` }" />
          </div>
          <span class="ov-bar-label mono">{{ idx % 3 === 0 || day.isToday ? (day.isToday ? '今天' : day.shortLabel) : '' }}</span>
        </div>
      </div>
    </div>
  </section>
</template>

<style scoped>
.history-overview {
  display: grid;
  grid-template-columns: minmax(0, 1.18fr) minmax(0, 1fr);
  gap: 16px;
  min-width: 0;
}

.ov-card {
  padding: 20px 22px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-width: 0;
}

.ov-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.ov-head h2 {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
  margin: 0;
}

.ov-sub {
  font-size: 12px;
  color: var(--ink-3);
}

.ov-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
  margin: 0;
}

.ov-metric {
  padding: 12px 13px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.62);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.07);
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.ov-metric dt {
  font-size: 12px;
  color: var(--ink-3);
}

.ov-metric dd {
  margin: 0;
  font-size: 21px;
  font-weight: 600;
  line-height: 1.2;
  color: var(--ink);
}

.ov-hint {
  font-size: 11.5px;
  color: var(--ink-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ov-modes {
  display: flex;
  flex-direction: column;
  gap: 9px;
  padding-top: 2px;
}

.ov-mode-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: var(--ink-3);
}

.ov-stacked-bar {
  display: flex;
  gap: 3px;
  height: 7px;
  border-radius: 99px;
  overflow: hidden;
  background: rgba(30, 52, 72, 0.08);
}

.ov-stacked-seg {
  min-width: 6px;
  border-radius: 99px;
  opacity: 0.88;
}

.ov-mode-legend {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-wrap: wrap;
  gap: 6px 14px;
}

.ov-mode-legend li {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--ink-2);
}

.ov-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  flex: none;
}

.ov-mode-val {
  color: var(--ink-3);
  font-size: 12px;
}

.ov-bars {
  flex: 1;
  min-height: 158px;
  display: grid;
  grid-template-columns: repeat(14, minmax(0, 1fr));
  gap: 6px;
  align-items: end;
  padding-top: 4px;
}

.ov-bar-col {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
  min-width: 0;
}

.ov-bar-count {
  font-size: 11px;
  line-height: 1;
  min-height: 11px;
  color: var(--ink-2);
}

.ov-bar-count.empty {
  opacity: 0;
}

.ov-bar-track {
  width: 100%;
  max-width: 22px;
  flex: 1;
  min-height: 98px;
  border-radius: 99px;
  padding: 3px;
  display: flex;
  align-items: flex-end;
  background: rgba(30, 52, 72, 0.06);
  box-shadow: inset 0 1px 2px rgba(30, 52, 72, 0.08);
}

.ov-bar-fill {
  width: 100%;
  border-radius: 99px;
  background: rgba(30, 52, 72, 0.14);
  transition: height 0.25s var(--ease-ui), background 0.2s var(--ease-ui);
}

.ov-bar-col.has .ov-bar-fill {
  background: linear-gradient(180deg, var(--f3), var(--accent));
  box-shadow: 0 2px 8px -2px rgba(29, 111, 168, 0.45);
}

.ov-bar-col.today.has .ov-bar-fill {
  background: linear-gradient(180deg, var(--f2), #086e59);
  box-shadow: 0 2px 10px -2px rgba(11, 138, 112, 0.5);
}

.ov-bar-label {
  font-size: 10.5px;
  line-height: 1.1;
  min-height: 12px;
  color: var(--ink-3);
  white-space: nowrap;
}

.ov-bar-col.today .ov-bar-label {
  color: var(--ink);
  font-weight: 600;
}

@media (max-width: 960px) {
  .history-overview {
    grid-template-columns: minmax(0, 1fr);
  }
}

@media (max-width: 600px) {
  .ov-card {
    padding: 16px;
  }
  .ov-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .ov-bars {
    gap: 4px;
    min-height: 138px;
  }
}
</style>
