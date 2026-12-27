<script setup lang="ts">
import { computed, useId } from 'vue'

export interface PrismPolygonAxis {
  key: string
  label: string
  /** 0..100 映射值（由真实业务状态或真实维度分数换算） */
  value: number
  /** 可选颜色；默认循环使用棱面五色 */
  color?: string
  /** 供辅助工具读出的真实说明 */
  detail?: string
}

const props = withDefaults(defineProps<{
  size?: number
  axes: PrismPolygonAxis[]
  referenceValues?: number[]
  showNames?: boolean
  highlight?: number | null
  ariaLabel?: string
}>(), {
  size: 240,
  showNames: false,
  highlight: null,
})

const emit = defineEmits<{ hover: [index: number | null]; select: [index: number] }>()
const gid = `pg-${useId().replace(/[^a-zA-Z0-9]/g, '')}`

const count = computed(() => Math.max(3, props.axes.length))
const extraX = computed(() => (props.showNames ? 140 : 0))
const svgWidth = computed(() => props.size + extraX.value)
const svgHeight = computed(() => props.size)
const padY = computed(() => (props.showNames ? 36 : 8))
const radius = computed(() => Math.max(24, props.size / 2 - padY.value))
const cx = computed(() => svgWidth.value / 2)
const cy = computed(() => svgHeight.value / 2)

function pointAt(i: number, value: number): [number, number] {
  const angle = -Math.PI / 2 + (i * Math.PI * 2) / count.value
  const r = (Math.max(0, Math.min(100, value)) / 100) * radius.value
  return [cx.value + Math.cos(angle) * r, cy.value + Math.sin(angle) * r]
}

function polygonPoints(values: number[]) {
  return values.map((v, i) => pointAt(i, v).map(n => n.toFixed(2)).join(',')).join(' ')
}

function labelPosition(i: number) {
  const angle = -Math.PI / 2 + (i * Math.PI * 2) / count.value
  const rx = radius.value + 16
  const ry = radius.value + 16
  const x = cx.value + Math.cos(angle) * rx
  const y = cy.value + Math.sin(angle) * ry + 4
  const cos = Math.cos(angle)
  const anchor = Math.abs(cos) < 0.25 ? 'middle' : cos > 0 ? 'start' : 'end'
  return { x, y, anchor }
}

const gridRings = computed(() => [50, 100].map(v => polygonPoints(Array.from({ length: count.value }, () => v))))
const solidPoints = computed(() => polygonPoints(props.axes.map(a => a.value)))
const refPoints = computed(() => (props.referenceValues?.length === count.value ? polygonPoints(props.referenceValues) : ''))
const computedAriaLabel = computed(() =>
  props.ariaLabel || props.axes.map(a => `${a.label}${a.detail ? `：${a.detail}` : ''}`).join('；'),
)
</script>

<template>
  <svg
    class="pentagon prism-polygon-svg"
    :width="svgWidth"
    :height="svgHeight"
    :style="{ maxWidth: `${svgWidth}px` }"
    :viewBox="`0 0 ${svgWidth} ${svgHeight}`"
    role="img"
    :aria-label="computedAriaLabel"
  >
    <defs>
      <linearGradient :id="gid" x1="0" y1="0" x2="1" y2="1">
        <stop offset="0" stop-color="var(--glass-a)" />
        <stop offset="1" stop-color="var(--glass-b)" />
      </linearGradient>
    </defs>

    <polygon v-for="(ring, idx) in gridRings" :key="idx" :points="ring" class="pg-grid" />
    <line
      v-for="(axis, i) in axes"
      :key="`ray-${axis.key}`"
      :x1="cx"
      :y1="cy"
      :x2="pointAt(i, 100)[0]"
      :y2="pointAt(i, 100)[1]"
      class="pg-grid"
    />

    <polygon v-if="refPoints" :points="refPoints" class="pg-line" fill="none" />
    <polygon :points="solidPoints" class="pg-solid" :fill="`url(#${gid})`" />

    <circle
      v-for="(axis, i) in axes"
      :key="`dot-${axis.key}`"
      :cx="pointAt(i, axis.value)[0]"
      :cy="pointAt(i, axis.value)[1]"
      :r="highlight === i ? 6 : 4"
      :fill="axis.color || `var(--f${i % 5})`"
      class="pg-dot"
    />

    <template v-if="showNames">
      <text
        v-for="(axis, i) in axes"
        :key="`name-${axis.key}`"
        :x="labelPosition(i).x"
        :y="labelPosition(i).y"
        :text-anchor="labelPosition(i).anchor"
        class="pg-name"
        :data-on="highlight === i"
      >
        {{ axis.label }}
      </text>
    </template>

    <circle
      v-for="(axis, i) in axes"
      :key="`hit-${axis.key}`"
      :cx="pointAt(i, Math.max(axis.value, 65))[0]"
      :cy="pointAt(i, Math.max(axis.value, 65))[1]"
      :r="Math.max(18, radius * 0.34)"
      fill="transparent"
      class="pg-hit"
      @pointerenter="emit('hover', i)"
      @pointerleave="emit('hover', null)"
      @click="emit('select', i)"
    />
  </svg>
</template>

<style scoped>
.prism-polygon-svg { display: block; width: 100%; height: auto; overflow: visible; }
.pg-hit { cursor: pointer; }
</style>
