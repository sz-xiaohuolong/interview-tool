<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { ArrowDown, ChevronLeft, ChevronRight, Code2, RotateCcw } from 'lucide-vue-next'
import PrismFacetTag from '../prism/PrismFacetTag.vue'

export interface TimelineTurn {
  id: string
  label: string
  shortTitle: string
  question: string
  answer?: string
  answerQuote?: string
  status: 'clear' | 'partial' | 'unverified'
  statusLabel: string
  kindLabel: string
  stageLabel?: string
  createdAt?: string
  hasCodeEvidence?: boolean
  observation?: string
  suggestion?: string
  facetIndex: number
}

const props = withDefaults(defineProps<{
  turns: TimelineTurn[]
  modelValue?: string
  title?: string
}>(), {
  title: '逐轮问答节拍与焦点回看',
})

const emit = defineEmits<{
  'update:modelValue': [id: string]
  locate: [id: string]
}>()

function pickInitialIndex(turns: TimelineTurn[], targetId?: string): number {
  if (!turns.length) return 0
  if (targetId) {
    const matched = turns.findIndex(turn => turn.id === targetId)
    if (matched >= 0) return matched
  }
  const firstPartial = turns.findIndex(turn => turn.status === 'partial')
  return firstPartial >= 0 ? firstPartial : 0
}

const selectedIndex = ref(pickInitialIndex(props.turns, props.modelValue))
const track = ref<HTMLElement | null>(null)

watch(() => [props.modelValue, props.turns.map(t => t.id).join('|')], () => {
  if (!props.turns.length) {
    selectedIndex.value = 0
    return
  }
  if (props.modelValue) {
    const idx = props.turns.findIndex(t => t.id === props.modelValue)
    if (idx >= 0) {
      selectedIndex.value = idx
      return
    }
  }
  if (selectedIndex.value >= props.turns.length) {
    selectedIndex.value = pickInitialIndex(props.turns)
  }
})

const activeTurn = computed<TimelineTurn | undefined>(() => props.turns[selectedIndex.value] ?? props.turns[0])
const isLast = computed(() => selectedIndex.value >= props.turns.length - 1)

function formatClock(iso?: string): string {
  if (!iso) return ''
  const date = new Date(iso)
  if (Number.isNaN(date.getTime())) return ''
  const hh = String(date.getHours()).padStart(2, '0')
  const mm = String(date.getMinutes()).padStart(2, '0')
  return `${hh}:${mm}`
}

function statusColor(status: TimelineTurn['status'], facetIndex: number): string {
  if (status === 'clear') return 'var(--f2)'
  if (status === 'partial') return 'var(--f1)'
  if (status === 'unverified') return '#8d9ba7'
  return `var(--f${((facetIndex % 5) + 5) % 5})`
}

function activeHighlightColor(turn?: TimelineTurn): string {
  if (!turn) return 'var(--f3)'
  if (turn.status === 'unverified') return '#7e90a0'
  return `var(--f${((turn.facetIndex % 5) + 5) % 5})`
}

function answerLength(turn: TimelineTurn): number {
  const text = (turn.answer || turn.answerQuote || '').trim()
  return text.length
}

interface WaveBar {
  id: string
  turnIndex: number
  height: number
  answered: boolean
}

interface TurnSegment {
  turnIndex: number
  startBar: number
  endBar: number
  centerPct: number
}

const waveData = computed(() => {
  const count = props.turns.length
  if (!count) return { bars: [] as WaveBar[], segments: [] as TurnSegment[] }
  const barsPerTurn = Math.max(4, Math.min(18, Math.round(92 / count)))
  const bars: WaveBar[] = []
  const segments: TurnSegment[] = []
  let maxLen = 1
  for (const turn of props.turns) {
    maxLen = Math.max(maxLen, answerLength(turn))
  }
  const logMax = Math.log1p(maxLen)

  props.turns.forEach((turn, turnIndex) => {
    const len = answerLength(turn)
    const answered = len > 0
    const normalized = answered ? Math.log1p(len) / Math.max(1, logMax) : 0
    const baseHeight = answered ? 0.28 + normalized * 0.66 : 0.1
    const startBar = bars.length

    for (let j = 0; j < barsPerTurn; j++) {
      // 前一根作为提问切换留白，其余柱条围绕真实回答长度做轻微确定性起伏
      if (j === 0 && turnIndex > 0) {
        bars.push({ id: `${turn.id}-gap-${j}`, turnIndex, height: 0.08, answered })
        continue
      }
      const wave = answered
        ? 0.8 + 0.22 * Math.sin(j * 1.15 + turnIndex * 2.1) * Math.cos(j * 0.45 + turnIndex)
        : 1
      const height = Math.max(0.08, Math.min(1, baseHeight * wave))
      bars.push({ id: `${turn.id}-${j}`, turnIndex, height, answered })
    }

    const endBar = bars.length - 1
    segments.push({ turnIndex, startBar, endBar, centerPct: 0 })
  })

  const totalBars = Math.max(1, bars.length)
  for (const seg of segments) {
    seg.centerPct = (((seg.startBar + seg.endBar + 1) / 2) / totalBars) * 100
  }

  return { bars, segments }
})

const playheadPct = computed(() => {
  const seg = waveData.value.segments[selectedIndex.value]
  return seg ? seg.centerPct : 0
})

const playheadTag = computed(() => {
  const turn = activeTurn.value
  if (!turn) return ''
  const clock = formatClock(turn.createdAt)
  return clock ? `${turn.label} · ${clock}` : `${turn.label} · ${turn.kindLabel}`
})

const displayQuote = computed(() => {
  const turn = activeTurn.value
  if (!turn) return { kind: 'empty', text: '' }
  if (turn.answerQuote?.trim()) return { kind: 'quote', text: turn.answerQuote.trim() }
  const raw = (turn.answer || '').trim()
  if (raw) {
    const trimmed = raw.length > 260 ? `${raw.slice(0, 260).trimEnd()}…` : raw
    return { kind: 'answer', text: trimmed }
  }
  return { kind: 'empty', text: '本题尚未作答，暂无原答文本。' }
})

function selectTurn(index: number) {
  if (!props.turns.length) return
  const clamped = Math.max(0, Math.min(props.turns.length - 1, index))
  selectedIndex.value = clamped
  const turn = props.turns[clamped]
  if (turn) emit('update:modelValue', turn.id)
}

function stepNext() {
  if (!props.turns.length) return
  if (isLast.value) selectTurn(0)
  else selectTurn(selectedIndex.value + 1)
}

function stepPrev() {
  if (!props.turns.length) return
  selectTurn(selectedIndex.value - 1)
}

function seekFromClientX(clientX: number) {
  const el = track.value
  if (!el || !props.turns.length) return
  const rect = el.getBoundingClientRect()
  if (rect.width <= 0) return
  const ratio = Math.max(0, Math.min(0.9999, (clientX - rect.left) / rect.width))
  const idx = Math.floor(ratio * props.turns.length)
  selectTurn(idx)
}

function onTrackKeydown(e: KeyboardEvent) {
  if (e.key === 'ArrowRight') {
    e.preventDefault()
    selectTurn(selectedIndex.value + 1)
  } else if (e.key === 'ArrowLeft') {
    e.preventDefault()
    selectTurn(selectedIndex.value - 1)
  } else if (e.key === 'Home') {
    e.preventDefault()
    selectTurn(0)
  } else if (e.key === 'End') {
    e.preventDefault()
    selectTurn(props.turns.length - 1)
  }
}

function locateActive() {
  if (activeTurn.value) emit('locate', activeTurn.value.id)
}
</script>

<template>
  <div v-if="turns.length && activeTurn" class="timeline-tape" data-timeline-tape>
    <div v-if="title" class="tape-heading">
      <h2>{{ title }}</h2>
      <span class="fine">柱高按各轮真实作答字数映射</span>
    </div>

    <section class="tape plate" aria-label="逐轮问答时间轴">
      <div class="tape-controls">
        <button
          type="button"
          class="tape-play"
          :aria-label="isLast ? '回到第 1 轮' : '查看下一轮'"
          :title="isLast ? '回到第 1 轮' : '查看下一轮'"
          data-tape-step
          @click="stepNext"
        >
          <RotateCcw v-if="isLast" :size="19" aria-hidden="true" />
          <ChevronRight v-else :size="22" aria-hidden="true" />
        </button>
        <div class="tape-step-meta">
          <span class="num tape-counter">{{ selectedIndex + 1 }} / {{ turns.length }}</span>
          <div class="tape-nav-mini">
            <button
              type="button"
              class="tape-mini-btn"
              aria-label="上一轮"
              :disabled="selectedIndex === 0"
              @click="stepPrev"
            >
              <ChevronLeft :size="14" aria-hidden="true" />
            </button>
            <button
              type="button"
              class="tape-mini-btn"
              aria-label="下一轮"
              :disabled="isLast"
              @click="selectTurn(selectedIndex + 1)"
            >
              <ChevronRight :size="14" aria-hidden="true" />
            </button>
          </div>
        </div>
      </div>

      <div class="tape-main">
        <div class="pins" role="group" aria-label="问答轮次节点">
          <button
            v-for="(turn, i) in turns"
            :key="turn.id"
            type="button"
            class="pin"
            :aria-pressed="i === selectedIndex"
            :data-kind="turn.status"
            :data-tape-pin="turn.id"
            :style="{ '--c': statusColor(turn.status, turn.facetIndex) }"
            :title="`${turn.label} · ${turn.statusLabel} · ${turn.question}`"
            @click="selectTurn(i)"
          >
            <i aria-hidden="true" />
            <span class="pin-label">{{ turn.label }}</span>
            <span class="pin-title">{{ turn.shortTitle }}</span>
            <Code2 v-if="turn.hasCodeEvidence" :size="12" class="pin-code" aria-label="含源码依据" />
          </button>
        </div>

        <div
          ref="track"
          class="tape-wave"
          role="slider"
          tabindex="0"
          aria-label="切换回看轮次"
          :aria-valuemin="1"
          :aria-valuemax="turns.length"
          :aria-valuenow="selectedIndex + 1"
          :aria-valuetext="`${activeTurn.label}：${activeTurn.shortTitle}（${activeTurn.statusLabel}）`"
          @keydown="onTrackKeydown"
          @click="seekFromClientX($event.clientX)"
        >
          <i
            v-for="bar in waveData.bars"
            :key="bar.id"
            :data-past="bar.turnIndex <= selectedIndex"
            :data-active="bar.turnIndex === selectedIndex"
            :data-empty="!bar.answered"
            :style="{
              height: `${Math.round(bar.height * 100)}%`,
              background: bar.turnIndex === selectedIndex ? activeHighlightColor(activeTurn) : undefined,
            }"
            aria-hidden="true"
          />
          <span class="playhead" :style="{ left: `${playheadPct}%` }" aria-hidden="true">
            <em class="num">{{ playheadTag }}</em>
          </span>
        </div>
      </div>
    </section>

    <Transition name="moment-fade" mode="out-in">
      <section :key="activeTurn.id" class="moment" aria-label="当前选中轮次焦点检视">
        <div class="moment-said">
          <div class="moment-meta">
            <PrismFacetTag :index="activeTurn.facetIndex" :color="statusColor(activeTurn.status, activeTurn.facetIndex)">
              {{ activeTurn.statusLabel }}
            </PrismFacetTag>
            <span class="moment-chip">{{ activeTurn.label }} · {{ activeTurn.kindLabel }}</span>
            <span v-if="activeTurn.stageLabel" class="moment-chip">{{ activeTurn.stageLabel }}</span>
            <span v-if="formatClock(activeTurn.createdAt)" class="moment-chip num">{{ formatClock(activeTurn.createdAt) }}</span>
            <span v-if="activeTurn.hasCodeEvidence" class="moment-chip is-code">
              <Code2 :size="12" aria-hidden="true" />含源码依据
            </span>
          </div>
          <h2>{{ activeTurn.question }}</h2>
          <blockquote :class="{ 'is-empty': displayQuote.kind === 'empty' }">
            <span v-if="displayQuote.kind === 'quote'" class="quote-caption">原答摘录</span>
            <span v-else-if="displayQuote.kind === 'answer'" class="quote-caption">你的原答</span>
            {{ displayQuote.text }}
          </blockquote>
          <p v-if="activeTurn.observation">{{ activeTurn.observation }}</p>
        </div>

        <div class="moment-better plate" :class="{ 'is-good': activeTurn.status === 'clear' && !activeTurn.suggestion }">
          <h3>{{ activeTurn.suggestion ? '改进建议 / 推荐思路' : activeTurn.status === 'clear' ? '本轮诊断说明' : '暂未生成改写建议' }}</h3>
          <blockquote v-if="activeTurn.suggestion">{{ activeTurn.suggestion }}</blockquote>
          <blockquote v-else-if="activeTurn.status === 'clear'">
            本轮关键要点已讲清；可定位下方完整逐题复核原文与技术依据。
          </blockquote>
          <blockquote v-else-if="activeTurn.status === 'unverified'">
            本题尚未形成足够验证证据，暂不生成改写建议，以免凭空推断。
          </blockquote>
          <blockquote v-else>
            暂无额外的改写建议，请结合下方完整逐题与追问依据继续核对。
          </blockquote>
          <div class="moment-actions">
            <button type="button" class="btn btn-ink btn-sm" data-tape-locate @click="locateActive">
              定位下方完整逐题
              <ArrowDown :size="14" aria-hidden="true" />
            </button>
          </div>
        </div>
      </section>
    </Transition>
  </div>
</template>

<style scoped>
.timeline-tape {
  display: grid;
  gap: 28px;
  min-width: 0;
}
.tape-heading {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}
.tape-heading h2 {
  font-size: 16px;
  font-weight: 600;
  color: var(--ink);
}
.tape {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr);
  gap: 22px;
  align-items: end;
  padding: 20px 28px 38px 22px;
  min-width: 0;
}
.tape-controls {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  margin-bottom: 4px;
}
.tape-play {
  width: 54px;
  height: 54px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  color: #fff;
  background: linear-gradient(180deg, #3a4550, #131920 65%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.28), 0 12px 20px -9px rgba(15, 25, 35, 0.6);
  transition: transform 0.15s ease, box-shadow 0.2s ease;
}
.tape-play:hover {
  transform: translateY(-1px);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.34), 0 14px 24px -9px rgba(15, 25, 35, 0.68);
}
.tape-play:active {
  transform: scale(0.95);
}
.tape-step-meta {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
}
.tape-counter {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ink-2);
  white-space: nowrap;
}
.tape-nav-mini {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.tape-mini-btn {
  width: 24px;
  height: 24px;
  border-radius: 8px;
  display: grid;
  place-items: center;
  border: 0;
  background: rgba(38, 60, 80, 0.08);
  color: var(--ink-2);
  transition: background 0.15s ease, color 0.15s ease;
}
.tape-mini-btn:hover:not(:disabled) {
  background: rgba(255, 255, 255, 0.92);
  color: var(--ink);
}
.tape-mini-btn:disabled {
  opacity: 0.38;
  cursor: not-allowed;
}

.tape-main {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.pins {
  display: flex;
  align-items: center;
  gap: 6px;
  overflow-x: auto;
  padding: 2px 2px 6px;
  scrollbar-width: thin;
}
.pin {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 11px 5px 8px;
  border: 0;
  border-radius: 99px;
  background: transparent;
  font-size: 12.5px;
  font-weight: 500;
  white-space: nowrap;
  color: var(--ink-2);
  transition: background 0.15s ease, color 0.15s ease, box-shadow 0.15s ease;
}
.pin i {
  width: 9px;
  height: 9px;
  border-radius: 50%;
  flex: none;
  background: var(--c);
}
.pin[data-kind="partial"] i {
  background: none;
  box-shadow: inset 0 0 0 2px var(--c);
}
.pin[data-kind="unverified"] i {
  background: rgba(141, 155, 167, 0.55);
}
.pin:hover {
  color: var(--ink);
  background: rgba(255, 255, 255, 0.52);
}
.pin[aria-pressed="true"] {
  color: var(--ink);
  background: #fff;
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.08), 0 6px 12px -6px rgba(30, 52, 72, 0.36);
}
.pin-label {
  font-weight: 600;
}
.pin-title {
  max-width: 12em;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--ink-3);
}
.pin[aria-pressed="true"] .pin-title {
  color: var(--ink-2);
}
.pin-code {
  color: var(--accent-ink);
  opacity: 0.85;
}

.tape-wave {
  position: relative;
  height: 76px;
  display: flex;
  align-items: center;
  gap: 2px;
  cursor: pointer;
  padding-inline: 2px;
  border-radius: 10px;
}
.tape-wave > i {
  flex: 1 1 0;
  min-width: 2px;
  border-radius: 3px;
  background: #b4c1cb;
  transition: background 0.2s ease, opacity 0.2s ease;
}
.tape-wave > i[data-empty="true"] {
  opacity: 0.45;
}
.tape-wave > i[data-past="true"] {
  background: #3c4853;
}
.tape-wave > i[data-active="true"] {
  opacity: 1;
}
.playhead {
  position: absolute;
  top: -4px;
  bottom: -8px;
  width: 2px;
  margin-left: -1px;
  border-radius: 2px;
  background: var(--ink);
  pointer-events: none;
  transition: left 0.22s var(--ease-ui);
}
.playhead em {
  position: absolute;
  top: 100%;
  left: 50%;
  transform: translateX(-50%);
  margin-top: 4px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
  color: var(--ink);
  padding: 1px 7px;
  border-radius: 99px;
  background: rgba(255, 255, 255, 0.78);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.06);
}

.moment {
  display: grid;
  grid-template-columns: minmax(0, 1.05fr) minmax(0, 0.95fr);
  gap: 36px;
  align-items: start;
  min-width: 0;
}
.moment-said {
  padding: 4px 0 0 4px;
  min-width: 0;
}
.moment-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 10px;
  margin-bottom: 12px;
}
.moment-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 9px;
  border-radius: 99px;
  font-size: 12px;
  color: var(--ink-2);
  background: rgba(38, 60, 80, 0.065);
  white-space: nowrap;
}
.moment-chip.is-code {
  color: var(--accent-ink);
  background: var(--accent-soft);
}
.moment-said h2 {
  font-size: 20px;
  line-height: 1.48;
  font-weight: 600;
  color: var(--ink);
  overflow-wrap: anywhere;
}
.moment-said blockquote {
  margin: 16px 0 12px;
  padding: 0 0 0 16px;
  border-left: 2px solid rgba(30, 52, 72, 0.18);
  font-size: 18px;
  line-height: 1.65;
  font-weight: 500;
  color: var(--ink);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.moment-said blockquote.is-empty {
  font-size: 14.5px;
  font-weight: 400;
  color: var(--ink-3);
  border-left-style: dashed;
}
.quote-caption {
  display: block;
  margin-bottom: 4px;
  font-size: 12px;
  font-weight: 500;
  color: var(--ink-3);
}
.moment-said p {
  color: var(--ink-2);
  max-width: 60ch;
  font-size: 14.5px;
  line-height: 1.75;
}

.moment-better {
  padding: 24px 26px;
  min-width: 0;
}
.moment-better h3 {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink-3);
  margin-bottom: 8px;
}
.moment-better blockquote {
  margin: 0 0 18px;
  padding: 0;
  border: 0;
  font-size: 15.5px;
  line-height: 1.8;
  color: var(--ink);
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.moment-better.is-good {
  background: linear-gradient(180deg, rgba(244, 252, 249, 0.9), rgba(249, 254, 252, 0.72));
}
.moment-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.moment-fade-enter-active,
.moment-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.2s var(--ease-ui);
}
.moment-fade-enter-from {
  opacity: 0;
  transform: translateY(6px);
}
.moment-fade-leave-to {
  opacity: 0;
}

@media (max-width: 960px) {
  .moment {
    grid-template-columns: minmax(0, 1fr);
    gap: 20px;
  }
}
@media (max-width: 640px) {
  .tape {
    grid-template-columns: minmax(0, 1fr);
    gap: 14px;
    padding: 16px 16px 38px;
  }
  .tape-controls {
    flex-direction: row;
    justify-content: space-between;
    width: 100%;
    margin-bottom: 0;
  }
  .tape-play {
    width: 46px;
    height: 46px;
  }
  .tape-step-meta {
    flex-direction: row;
    gap: 10px;
  }
  .tape-mini-btn {
    width: 34px;
    height: 34px;
  }
  .pin-title {
    display: none;
  }
  .tape-wave {
    height: 60px;
    gap: 1px;
  }
  .moment-said blockquote {
    font-size: 16px;
  }
  .moment-better {
    padding: 18px;
  }
  .moment-actions .btn {
    min-height: 44px;
    width: 100%;
  }
}
</style>
