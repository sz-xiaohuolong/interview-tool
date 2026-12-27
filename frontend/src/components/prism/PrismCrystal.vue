<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import PrismPolygon, { type PrismPolygonAxis } from './PrismPolygon.vue'
import { applyRotation, buildPlanes, facetAngle, facetRadius, PRISM_FACET_COLORS, rotation, TOTAL_PLANES } from './geometry'
import { FRAG, VERT } from './shader'

const props = withDefaults(defineProps<{
  /** 五个切面的相对半径权重（0..100），用于真实状态形态或平衡氛围锚点 */
  scores?: number[]
  /** 每个切面的微光强度 0..1 */
  glow?: number[]
  active?: number | null
  dark?: boolean
  beam?: number
  center?: [number, number]
  scale?: number
  /** 外部能量脉冲 0..1（如思考中或语音听写中） */
  energy?: number
  /** 当为 true 时在内部渲染 5 个跟随晶体旋转的锚点标签插槽 */
  showLabels?: boolean
  labelRadius?: number
  fallbackAxes?: PrismPolygonAxis[]
  fallbackSize?: number
}>(), {
  scores: () => [76, 76, 76, 76, 76],
  active: null,
  dark: false,
  beam: 1,
  center: () => [0.5, 0.5],
  scale: 0.3,
  energy: 0,
  showLabels: false,
  labelRadius: 1.34,
  fallbackSize: 280,
})

const wrap = ref<HTMLDivElement | null>(null)
const canvas = ref<HTMLCanvasElement | null>(null)
const labelEls = ref<(HTMLDivElement | null)[]>([])
const failed = ref(false)

const normalizedScores = computed(() =>
  Array.from({ length: 5 }, (_, i) => props.scores[i] ?? 76),
)

const resolvedFallbackAxes = computed<PrismPolygonAxis[]>(() =>
  props.fallbackAxes?.length
    ? props.fallbackAxes
    : normalizedScores.value.map((value, i) => ({
        key: `facet-${i}`,
        label: '',
        value,
        color: `var(--f${i})`,
      })),
)

const hexToRgb = (h: string) => [1, 3, 5].map(i => (parseInt(h.slice(i, i + 2), 16) / 255) ** 1.15)

let cleanup: (() => void) | null = null

onMounted(() => {
  const cv = canvas.value
  const host = wrap.value
  if (!cv || !host) {
    failed.value = true
    return
  }

  let gl: WebGL2RenderingContext | null = null
  try {
    gl = cv.getContext('webgl2', {
      alpha: true,
      premultipliedAlpha: true,
      antialias: false,
      powerPreference: 'high-performance',
    })
  } catch {
    gl = null
  }
  if (!gl) {
    failed.value = true
    return
  }

  const compile = (type: number, src: string) => {
    const shader = gl!.createShader(type)
    if (!shader) return null
    gl!.shaderSource(shader, src)
    gl!.compileShader(shader)
    if (!gl!.getShaderParameter(shader, gl!.COMPILE_STATUS)) {
      gl!.deleteShader(shader)
      return null
    }
    return shader
  }

  const vert = compile(gl.VERTEX_SHADER, VERT)
  const frag = compile(gl.FRAGMENT_SHADER, FRAG)
  const prog = gl.createProgram()
  if (!vert || !frag || !prog) {
    if (vert) gl.deleteShader(vert)
    if (frag) gl.deleteShader(frag)
    if (prog) gl.deleteProgram(prog)
    failed.value = true
    return
  }

  gl.attachShader(prog, vert)
  gl.attachShader(prog, frag)
  gl.linkProgram(prog)
  gl.deleteShader(vert)
  gl.deleteShader(frag)
  if (!gl.getProgramParameter(prog, gl.LINK_STATUS)) {
    gl.deleteProgram(prog)
    failed.value = true
    return
  }

  gl.useProgram(prog)
  const buf = gl.createBuffer()
  gl.bindBuffer(gl.ARRAY_BUFFER, buf)
  gl.bufferData(gl.ARRAY_BUFFER, new Float32Array([-1, -1, 3, -1, -1, 3]), gl.STATIC_DRAW)
  const loc = gl.getAttribLocation(prog, 'a')
  gl.enableVertexAttribArray(loc)
  gl.vertexAttribPointer(loc, 2, gl.FLOAT, false, 0, 0)

  const u = (name: string) => gl!.getUniformLocation(prog, name)
  const U = {
    res: u('uRes'),
    center: u('uCenter'),
    scale: u('uScale'),
    time: u('uTime'),
    dark: u('uDark'),
    energy: u('uEnergy'),
    beam: u('uBeam'),
    rot: u('uRot'),
    planes: u('uP[0]'),
    col: u('uCol[0]'),
    glow: u('uGlow[0]'),
  }
  gl.uniform3fv(U.col, PRISM_FACET_COLORS.flatMap(hexToRgb))

  const reduced = typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const planes = new Float32Array(TOTAL_PLANES * 4)
  const radii = normalizedScores.value.map(s => facetRadius(s) * (reduced ? 1 : 0.72))
  const glows = [0, 0, 0, 0, 0]
  const ptr = { x: 0, y: 0, sx: 0, sy: 0 }
  let darkness = props.dark ? 1 : 0
  let beamNow = reduced ? props.beam : 0
  let energyNow = props.energy
  let raf = 0
  let visible = true
  let dpr = Math.min(window.devicePixelRatio || 1, 2)
  let slow = 0
  let last = performance.now()
  const start = last

  const resize = () => {
    const r = host.getBoundingClientRect()
    cv.width = Math.max(1, Math.round(r.width * dpr))
    cv.height = Math.max(1, Math.round(r.height * dpr))
  }

  const ro = typeof ResizeObserver !== 'undefined' ? new ResizeObserver(resize) : null
  ro?.observe(host)

  const io = typeof IntersectionObserver !== 'undefined'
    ? new IntersectionObserver(([entry]) => {
        visible = entry?.isIntersecting ?? true
        if (visible && !raf) {
          last = performance.now()
          raf = requestAnimationFrame(frame)
        }
      })
    : null
  io?.observe(host)

  const onMove = (e: PointerEvent) => {
    if (window.innerWidth > 0 && window.innerHeight > 0) {
      ptr.x = (e.clientX / window.innerWidth) * 2 - 1
      ptr.y = (e.clientY / window.innerHeight) * 2 - 1
    }
  }
  window.addEventListener('pointermove', onMove, { passive: true })

  function frame(now: number) {
    raf = 0
    if (!visible || !gl || !cv || !host) return
    const dt = Math.min((now - last) / 1000, 0.05)
    if (now - last > 30 && now - start > 1500) {
      if (++slow > 40 && dpr > 1) {
        dpr = Math.max(1, dpr - 0.5)
        slow = 0
        resize()
      }
    } else {
      slow = Math.max(0, slow - 1)
    }
    last = now

    const t = reduced ? 3 : (now - start) / 1000
    const ease = (k: number) => (reduced ? 1 : 1 - Math.exp(-dt * k))
    const targetScores = normalizedScores.value
    for (let i = 0; i < 5; i++) {
      radii[i] = (radii[i] ?? 0.8) + (facetRadius(targetScores[i] ?? 76) - (radii[i] ?? 0.8)) * ease(2.2)
      const targetGlow = props.active === i ? 1 : (props.glow?.[i] ?? 0) * (props.active === null ? 1 : 0.25)
      glows[i] = (glows[i] ?? 0) + (targetGlow - (glows[i] ?? 0)) * ease(6)
    }
    darkness += ((props.dark ? 1 : 0) - darkness) * ease(3)
    beamNow += (props.beam - beamNow) * ease(1.6)
    energyNow += (props.energy - energyNow) * ease(12)
    ptr.sx += (ptr.x - ptr.sx) * ease(3)
    ptr.sy += (ptr.y - ptr.sy) * ease(3)

    const rot = rotation(
      -0.46 + Math.sin(t * 0.31) * 0.07 + ptr.sy * 0.16,
      0.34 + Math.sin(t * 0.23) * 0.11 + ptr.sx * 0.24,
      Math.sin(t * 0.17) * 0.07,
    )
    buildPlanes(radii.map(r => r * (1 + energyNow * 0.035)), planes)

    gl.viewport(0, 0, cv.width, cv.height)
    gl.uniform2f(U.res, cv.width, cv.height)
    gl.uniform2f(U.center, props.center[0], 1 - props.center[1])
    gl.uniform1f(U.scale, props.scale)
    gl.uniform1f(U.time, t)
    gl.uniform1f(U.dark, darkness)
    gl.uniform1f(U.energy, energyNow)
    gl.uniform1f(U.beam, beamNow)
    gl.uniformMatrix3fv(U.rot, false, rot)
    gl.uniform4fv(U.planes, planes)
    gl.uniform1fv(U.glow, glows)
    gl.drawArrays(gl.TRIANGLES, 0, 3)

    if (props.showLabels) {
      const w = host.clientWidth
      const h = host.clientHeight
      for (let i = 0; i < 5; i++) {
        const el = labelEls.value[i]
        if (!el) continue
        const a = facetAngle(i)
        const p = applyRotation(rot, [Math.cos(a) * props.labelRadius, Math.sin(a) * props.labelRadius, 0])
        const k = 5.2 / (5.2 - p[2])
        const tx = props.center[0] * w + p[0] * k * props.scale * h
        const ty = props.center[1] * h - p[1] * k * props.scale * h
        el.style.transform = `translate(-50%,-50%) translate(${tx}px, ${ty}px)`
      }
    }

    if (!reduced) {
      raf = requestAnimationFrame(frame)
    }
  }

  resize()
  raf = requestAnimationFrame(frame)

  cleanup = () => {
    cancelAnimationFrame(raf)
    raf = 0
    visible = false
    ro?.disconnect()
    io?.disconnect()
    window.removeEventListener('pointermove', onMove)
    gl?.deleteProgram(prog)
    gl?.deleteBuffer(buf)
  }
})

onBeforeUnmount(() => {
  cleanup?.()
  cleanup = null
})
</script>

<template>
  <div ref="wrap" class="crystal">
    <canvas ref="canvas" aria-hidden="true" />
    <div v-if="failed" class="crystal-fallback" aria-hidden="true">
      <PrismPolygon :size="fallbackSize" :axes="resolvedFallbackAxes" :highlight="active" />
    </div>
    <template v-if="showLabels && !failed">
      <div
        v-for="i in 5"
        :key="i - 1"
        :ref="el => { labelEls[i - 1] = el as HTMLDivElement | null }"
        class="crystal-label"
      >
        <slot name="label" :index="i - 1" />
      </div>
    </template>
  </div>
</template>
