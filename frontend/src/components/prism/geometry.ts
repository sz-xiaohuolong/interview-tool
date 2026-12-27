/**
 * 晶体几何：一颗五边形切割的玻璃，由半空间（平面）求交而成。
 * 每个切面到中心的距离可由状态权重决定，用于渲染真实多维立体棱面或状态锚点。
 */
export const MAIN_PLANES = 17
export const TOTAL_PLANES = 47

export const PRISM_FACET_COLORS = ['#D5382F', '#DB9E22', '#0B8A70', '#46A3E4', '#6B3CC4'] as const

export const facetAngle = (i: number) => Math.PI / 2 - (i * Math.PI * 2) / 5

/** 0-100 权重 → 切面半径。压缩区间，低值也保持玻璃体积感。 */
export const facetRadius = (score: number) => 0.5 + (Math.max(0, Math.min(100, score)) / 100) * 0.52

const H = 0.1
const CROWN = (40 * Math.PI) / 180
const PAV = (44 * Math.PI) / 180
type Plane = [number, number, number, number]

function bevel(a: Plane, b: Plane, inset: number): Plane {
  const x = a[0] + b[0]
  const y = a[1] + b[1]
  const z = a[2] + b[2]
  const l = Math.hypot(x, y, z)
  return [x / l, y / l, z / l, (a[3] + b[3]) / l - inset]
}

export function buildPlanes(radii: number[], out: Float32Array) {
  const girdle: Plane[] = []
  const crown: Plane[] = []
  const pav: Plane[] = []
  for (let i = 0; i < 5; i++) {
    const a = facetAngle(i)
    const c = Math.cos(a)
    const s = Math.sin(a)
    const r = radii[i] ?? 0.88
    girdle.push([c, s, 0, r])
    crown.push([c * Math.cos(CROWN), s * Math.cos(CROWN), Math.sin(CROWN), r * Math.cos(CROWN) + H * Math.sin(CROWN)])
    pav.push([c * Math.cos(PAV), s * Math.cos(PAV), -Math.sin(PAV), r * Math.cos(PAV) + H * Math.sin(PAV)])
  }
  const table: Plane = [0, 0, 1, 0.42]
  const culet: Plane = [0, 0, -1, 0.72]
  const all: Plane[] = [...girdle, ...crown, ...pav, table, culet]
  for (let i = 0; i < 5; i++) {
    const j = (i + 1) % 5
    all.push(bevel(girdle[i]!, girdle[j]!, 0.012))
    all.push(bevel(crown[i]!, crown[j]!, 0.01))
    all.push(bevel(crown[i]!, table, 0.009))
    all.push(bevel(crown[i]!, girdle[i]!, 0.009))
    all.push(bevel(pav[i]!, pav[j]!, 0.01))
    all.push(bevel(pav[i]!, girdle[i]!, 0.008))
  }
  all.forEach((p, i) => out.set(p, i * 4))
}

/** 列主序 mat3：Rx(tx) · Ry(ty) · Rz(tz) */
export function rotation(tx: number, ty: number, tz: number): number[] {
  const cx = Math.cos(tx), sx = Math.sin(tx)
  const cy = Math.cos(ty), sy = Math.sin(ty)
  const cz = Math.cos(tz), sz = Math.sin(tz)
  return [
    cy * cz, cx * sz + sx * sy * cz, sx * sz - cx * sy * cz,
    -cy * sz, cx * cz - sx * sy * sz, sx * cz + cx * sy * sz,
    sy, -sx * cy, cx * cy,
  ]
}

export const applyRotation = (m: number[], v: [number, number, number]): [number, number, number] => [
  m[0]! * v[0] + m[3]! * v[1] + m[6]! * v[2],
  m[1]! * v[0] + m[4]! * v[1] + m[7]! * v[2],
  m[2]! * v[0] + m[5]! * v[1] + m[8]! * v[2],
]
