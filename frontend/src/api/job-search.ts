import { post, request } from '../api'
export const jobSources = [{ value: 'BOSS', label: 'BOSS 直聘' }, { value: 'LIEPIN', label: '猎聘' }, { value: 'ZHAOPIN', label: '智联招聘' }, { value: 'CODEFATHER', label: '编程导航' }] as const
export type JobSource = typeof jobSources[number]['value']
export const jobTypes = [
  { value: 'DAILY_INTERNSHIP', label: '日常实习' },
  { value: 'SUMMER_INTERNSHIP', label: '暑期实习' },
  { value: 'CAMPUS', label: '校招' },
  { value: 'FULL_TIME', label: '正式岗位' },
] as const
export type JobType = typeof jobTypes[number]['value'] | 'UNKNOWN'
export const codefatherPositionTags = [
  '后端开发', '人工智能/算法', 'AI应用', 'Agent',
  '前端开发', '研发工程师', '客户端开发', '测试',
  '运维', '数据', '硬件工程师', '产品',
] as const
export function parseSearchKeywords(raw: string): string[] {
  const trimmed = raw.trim()
  if (!trimmed || trimmed === '*' || trimmed === '全部') return []
  const seen = new Set<string>()
  const result: string[] = []
  for (const part of trimmed.split(/[\s,，、;；|]+/)) {
    const cleaned = part.trim()
    if (!cleaned || cleaned === '*' || cleaned === '全部') continue
    const key = cleaned.toLowerCase()
    if (seen.has(key)) continue
    seen.add(key)
    result.push(cleaned)
    if (result.length >= 8) break
  }
  return result
}
export const recruitTypes = [
  { value: '', label: '全部类型' },
  { value: 'INTERNSHIP', label: '实习' },
  { value: 'CAMPUS', label: '校招' },
  { value: 'FULL_TIME', label: '正式（社招）' },
] as const
export type RecruitType = Exclude<typeof recruitTypes[number]['value'], ''>
export interface JobRecord {
  key: string; source: JobSource; sourceId: string; title: string; company: string; city: string; location: string; url: string
  salaryText: string; salaryMinK: number | null; salaryMaxK: number | null; salaryMonths: number | null
  experienceText: string | null; educationText: string | null; description: string | null
  fetchedAt: string; detailFetchedAt?: string | null; publishedAt?: string | null; savedAt?: string; jobType?: JobType | null
}
export interface SourceProgress { source: JobSource; status: 'SEARCHING' | 'READY' | 'EMPTY' | 'FAILED' | 'ENDED' | 'LIMIT' | 'STOPPED'; count: number; hasMore: boolean; errorCode?: string | null; errorMessage?: string | null }
export interface SearchInput { keyword: string; cityId: string; sources: JobSource[]; recruitType?: RecruitType }
export interface TaskSnapshot { id: string; keyword: string; cityId: string; cityName: string; status: 'RUNNING' | 'IDLE' | 'STOPPED'; revision: number; sources: SourceProgress[]; jobs: JobRecord[]; recruitType?: RecruitType | null }
export interface Favorite { id: string; createdAt: string; sources: JobRecord[] }
export interface JobSourceLink { materialId: string; source: JobSource; sourceId: string; url: string; fetchedAt: string; contentEdited: boolean }
export interface SaveJdInput { taskId?: string; favoriteId?: string; jobKey: string; name: string; content: string }
const base = '/job-search'
const task = (id: string) => `${base}/tasks/${encodeURIComponent(id)}`
export const jobSearch = {
  cities: () => request<{ id: string; name: string }[]>(`${base}/cities`),
  start: (input: SearchInput) => post<TaskSnapshot>(`${base}/tasks`, input),
  task: (id: string) => request<TaskSnapshot>(task(id)),
  more: (id: string) => post<TaskSnapshot>(`${task(id)}/more`),
  retry: (id: string, source: JobSource) => post<TaskSnapshot>(`${task(id)}/retry`, { source }),
  stop: (id: string, keepalive = false) => request<TaskSnapshot>(`${task(id)}/stop`, { method: 'POST', body: '{}', ...(keepalive ? { keepalive: true } : {}) }),
  detail: (id: string, key: string) => post<JobRecord>(`${task(id)}/jobs/${encodeURIComponent(key)}/detail`),
  favorites: () => request<Favorite[]>(`${base}/favorites`),
  favorite: (input: { taskId: string; jobKeys: string[]; favoriteId?: string }) => post<Favorite>(`${base}/favorites`, input),
  removeFavorite: (id: string) => request<void>(`${base}/favorites/${encodeURIComponent(id)}`, { method: 'DELETE' }),
  lookup: (keys: string[]) => post<Record<string, JobSourceLink | null>>(`${base}/jd-links/lookup`, { keys }),
  saveJd: (input: SaveJdInput) => post<{ materialId: string; created: boolean; source: JobSourceLink }>(`${base}/jd`, input),
}
export const sourceLabel = (source: JobSource) => jobSources.find(item => item.value === source)?.label || source
export const jobTypeLabel = (type?: JobType | null) => jobTypes.find(item => item.value === type)?.label || '未知类型'
export const recruitTypeLabel = (type?: RecruitType | '' | null) => recruitTypes.find(item => item.value === type)?.label || '全部类型'
