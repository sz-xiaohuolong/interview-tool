<script setup lang="ts">
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute, useRouter } from 'vue-router'
import { ArrowLeft, Bookmark, Check, ChevronDown, ExternalLink, Search, SlidersHorizontal, X } from 'lucide-vue-next'
import { errorMessage } from '../../api'
import { dateTime } from '../../format'
import { codefatherPositionTags, jobSearch, jobSources, jobTypes, jobTypeLabel, parseSearchKeywords, recruitTypes, recruitTypeLabel, sourceLabel, type Favorite, type JobRecord, type JobSource, type JobSourceLink, type RecruitType, type SaveJdInput, type SearchInput, type SourceProgress, type TaskSnapshot } from '../../api/job-search'
import { deduplicateJobs, defaultFilters, groupJobs, matchesJob, originalOptions, sourceDifference, type JobGroup } from './job-search-model'
import Notice from '../../components/common/Notice.vue'
import EmptyState from '../../components/common/EmptyState.vue'
import LoadingState from '../../components/common/LoadingState.vue'
import Modal from '../../components/common/Modal.vue'

type Tab = 'search' | 'favorites'
type Row = JobGroup & { representative: JobRecord; favorite?: Favorite }
const router = useRouter(), route = useRoute()
const tab = ref<Tab>(route.query.tab === 'favorites' ? 'favorites' : 'search')
const page = ref<HTMLElement>(), workspace = ref<HTMLElement>(), list = ref<HTMLElement>(), detail = ref<HTMLElement>(), cityField = ref<HTMLElement>()
const dual = ref(false), workspaceHeight = ref(500), filtersOpen = ref(false), openingSingleDetail = ref(false)
const cities = ref<{ id: string; name: string }[]>([]), citiesLoading = ref(true), citiesError = ref('')
const keyword = ref(''), cityInput = ref(''), recruitType = ref<RecruitType | ''>(''), selectedSources = ref<JobSource[]>(jobSources.map(item => item.value))
const parsedKeywords = computed(() => parseSearchKeywords(keyword.value))
function hasKeywordTag(tag: string) {
  const lower = tag.toLowerCase()
  return parsedKeywords.value.some(term => term.toLowerCase() === lower)
}
function toggleKeywordTag(tag: string) {
  const current = parsedKeywords.value
  const lower = tag.toLowerCase()
  keyword.value = hasKeywordTag(tag)
    ? current.filter(term => term.toLowerCase() !== lower).join(' ')
    : [...current, tag].join(' ')
}
function removeKeywordToken(token: string) {
  const lower = token.toLowerCase()
  keyword.value = parsedKeywords.value.filter(term => term.toLowerCase() !== lower).join(' ')
}
const cityOpen = ref(false), cityActiveIndex = ref(0), suppressCityFocus = ref(false)
const city = computed(() => cities.value.find(item => item.name === cityInput.value.trim()))
const filteredCities = computed(() => {
  const query = cityInput.value.trim().toLocaleLowerCase()
  return query ? cities.value.filter(item => item.name.toLocaleLowerCase().includes(query)) : cities.value
})
const cityQuickPicks = computed(() => cities.value.slice(0, 4))
const task = ref<TaskSnapshot | null>(null), creating = ref(false), actionBusy = ref(false), taskError = ref(''), validation = ref(''), notice = ref('')
const favorites = ref<Favorite[]>([]), favoritesLoading = ref(true), favoritesError = ref(''), favoritesReady = ref(false)
const filters = ref(defaultFilters()), salaryMin = ref(''), salaryMax = ref(''), salaryError = ref('')
const experienceOptions = ref<string[]>([]), educationOptions = ref<string[]>([])
const selection = ref<Record<Tab, string | null>>({ search: null, favorites: null })
const currentPage = ref(1)
const pageSize = 20
const selectedKey = computed(() => selection.value[tab.value])
const mobileDetail = computed(() => !dual.value && (!!route.query.job || openingSingleDetail.value))
const detailStates = ref<Record<string, { loading: boolean; error: string }>>({})
const details = ref<Record<string, JobRecord>>({})
const links = ref<Record<string, JobSourceLink | null>>({}), linkStates = ref<Record<string, 'loading' | 'ready' | 'error'>>({})
const favoriteBusy = ref<Record<string, boolean>>({}), favoriteErrors = ref<Record<string, string>>({})
const cancelTarget = ref<Favorite | null>(null), cancelBusy = ref(false), cancelError = ref('')
const jdOpen = ref(false), jdBusy = ref(false), jdError = ref(''), jdName = ref(''), jdContent = ref('')
const jdContext = ref<{ job: JobRecord; taskId?: string; favoriteId?: string; initialName: string; initialContent: string } | null>(null)
let epoch = 0, searchIdentity = 0, lifecycle = 0, pollTimer: ReturnType<typeof setTimeout> | undefined, left = false, firstSearchResult = false, firstFavoriteResult = false
let observer: ResizeObserver | undefined
const firstSeen = new Map<string, number>()
const listWorkspaceTop: Record<Tab, number> = { search: 360, favorites: 360 }
const scroll = { search: { page: 0, list: 0, detail: 0 }, favorites: { page: 0, list: 0, detail: 0 } }
const focusKeys: Record<Tab, string | null> = { search: null, favorites: null }
const allJobs = computed(() => deduplicateJobs((task.value?.jobs || []).map(job => details.value[job.key] || job)))
const searchRows = computed<Row[]>(() => groupJobs(allJobs.value).flatMap(group => {
  const representative = group.sources.filter(job => matchesJob(job, filters.value)).sort((a, b) => (firstSeen.get(a.key) ?? Infinity) - (firstSeen.get(b.key) ?? Infinity))[0]
  return representative ? [{ ...group, id: representative.key, representative }] : []
}))
const favoriteRows = computed<Row[]>(() => [...favorites.value].sort((a, b) => b.createdAt.localeCompare(a.createdAt) || a.id.localeCompare(b.id)).filter(item => item.sources.length).map(item => ({ id: item.id, sources: item.sources, representative: item.sources[0]!, favorite: item })))
const rows = computed(() => tab.value === 'search' ? searchRows.value : favoriteRows.value)
const totalPages = computed(() => Math.max(1, Math.ceil(rows.value.length / pageSize)))
const pagedRows = computed(() => rows.value.slice((currentPage.value - 1) * pageSize, currentPage.value * pageSize))
const pageStart = computed(() => rows.value.length ? (currentPage.value - 1) * pageSize + 1 : 0)
const pageEnd = computed(() => Math.min(currentPage.value * pageSize, rows.value.length))
const paginationItems = computed<(number | 'ellipsis')[]>(() => {
  const total = totalPages.value
  if (total <= 7) return Array.from({ length: total }, (_, index) => index + 1)
  const current = currentPage.value
  const items: (number | 'ellipsis')[] = [1]
  if (current > 3) items.push('ellipsis')
  for (let value = Math.max(2, current - 1); value <= Math.min(total - 1, current + 1); value++) items.push(value)
  if (current < total - 2) items.push('ellipsis')
  items.push(total)
  return items
})
const selectedRow = computed(() => rows.value.find(row => row.sources.some(job => job.key === selectedKey.value)))
const selectedJob = computed(() => selectedRow.value?.sources.find(job => job.key === selectedKey.value) || null)
const currentDetailState = computed(() => selectedJob.value ? detailStates.value[selectedJob.value.key] : undefined)
const currentLinkState = computed(() => selectedJob.value ? linkStates.value[selectedJob.value.key] : undefined)
const running = computed(() => task.value?.sources.some(item => item.status === 'SEARCHING') || false)
const changed = computed(() => !!task.value && (keyword.value !== task.value.keyword || city.value?.id !== task.value.cityId || (recruitType.value || null) !== (task.value.recruitType || null) || selectedSources.value.join(',') !== task.value.sources.map(item => item.source).join(',')))
const filterCount = computed(() => Number(!!filters.value.source) + Number(!!filters.value.jobType) + Number(filters.value.minK != null || filters.value.maxK != null) + Number(!!filters.value.experience) + Number(!!filters.value.education) + Number(!filters.value.unknownSalary) + Number(!filters.value.unknownJobType) + Number(!filters.value.unknownExperience) + Number(!filters.value.unknownEducation))
const canMore = computed(() => task.value?.status !== 'STOPPED' && task.value?.sources.some(item => item.hasMore && item.count < 100 && item.status === 'READY'))
const linkKeys = computed(() => [...new Set([...allJobs.value.map(job => job.key), ...favorites.value.flatMap(item => item.sources.map(job => job.key))])])

function measure() {
  if (!page.value) return
  const width = page.value.clientWidth ? page.value.clientWidth - parseFloat(getComputedStyle(page.value).paddingLeft || '0') - parseFloat(getComputedStyle(page.value).paddingRight || '0') : window.innerWidth - 280
  // 单列详情会隐藏条件区，沿用列表起点，避免隐藏后又被误判为双栏。
  if (!mobileDetail.value && workspace.value) listWorkspaceTop[tab.value] = workspace.value.getBoundingClientRect().top + window.scrollY
  const available = window.innerHeight - listWorkspaceTop[tab.value] - 24
  workspaceHeight.value = Math.max(360, available)
  const nextDual = width >= 960 && available >= 360
  const activelyReading = selectedRow.value?.sources.some(job => job.key === focusKeys[tab.value])
  if (dual.value && !nextDual && activelyReading && selectedJob.value && detail.value && !route.query.job) {
    // 保留正在阅读的详情及其 DOM，成功提示或视口变化不能把操作入口卸载。
    rememberScroll(); focusKeys[tab.value] = selectedJob.value.key; openingSingleDetail.value = true
    void router.replace({ path: '/job-search', query: { ...(tab.value === 'favorites' ? { tab: 'favorites' } : {}), job: selectedJob.value.key } }).finally(() => { openingSingleDetail.value = false })
  }
  dual.value = nextDual
}
function rememberScroll() { scroll[tab.value] = { page: window.scrollY, list: list.value?.scrollTop || 0, detail: detail.value?.scrollTop || 0 } }
async function restoreScroll(value: Tab, focus = false) {
  await nextTick()
  if (list.value) list.value.scrollTop = scroll[value].list
  if (detail.value) detail.value.scrollTop = scroll[value].detail
  window.scrollTo?.({ top: scroll[value].page, behavior: 'instant' })
  if (focus) Array.from(document.querySelectorAll<HTMLElement>('[data-job-select]')).find(item => item.dataset.jobSelect === focusKeys[value])?.focus({ preventScroll: true })
}
async function setTab(value: Tab) {
  if (tab.value === value) return
  rememberScroll(); tab.value = value; currentPage.value = 1
  await router.replace({ path: '/job-search', query: value === 'favorites' ? { tab: 'favorites' } : {} })
  await restoreScroll(value)
}
function tabKey(event: KeyboardEvent) {
  if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
  event.preventDefault(); const value = event.key === 'Home' ? 'search' : event.key === 'End' ? 'favorites' : tab.value === 'search' ? 'favorites' : 'search'
  void setTab(value); nextTick(() => document.getElementById(`jobs-tab-${value}`)?.focus())
}
async function choose(row: Row) {
  rememberScroll(); selection.value[tab.value] = row.representative.key; focusKeys[tab.value] = row.representative.key
  if (!dual.value) { await router.push({ path: '/job-search', query: { ...(tab.value === 'favorites' ? { tab: 'favorites' } : {}), job: row.representative.key } }); await nextTick(); window.scrollTo?.({ top: 0, behavior: 'instant' }); document.getElementById('job-detail-title')?.focus() }
}
function chooseSource(key: string) { focusKeys[tab.value] = selectedRow.value?.representative.key || null; selection.value[tab.value] = key }
async function backToList() {
  await router.replace({ path: '/job-search', query: tab.value === 'favorites' ? { tab: 'favorites' } : {} })
  await restoreScroll(tab.value, true)
}
function clearFilters() { filters.value = defaultFilters(); salaryMin.value = ''; salaryMax.value = ''; salaryError.value = ''; currentPage.value = 1 }
function commitSalary() {
  const min = salaryMin.value.trim() ? Number(salaryMin.value) : null, max = salaryMax.value.trim() ? Number(salaryMax.value) : null
  if ((min != null && (!Number.isFinite(min) || min < 0)) || (max != null && (!Number.isFinite(max) || max < 0)) || (min != null && max != null && min > max)) { salaryError.value = '月薪须为非负数，且下限不能高于上限；仍保留上一次有效筛选。'; return }
  salaryError.value = ''; filters.value.minK = min; filters.value.maxK = max
}
function stopPolling() { if (pollTimer) clearTimeout(pollTimer); pollTimer = undefined }
function valid(id: string, generation: number) { return !left && epoch === generation && task.value?.id === id }
function schedulePoll() {
  stopPolling(); if (!task.value || !running.value || left) return
  const id = task.value.id, generation = epoch
  pollTimer = setTimeout(async () => {
    try { const result = await jobSearch.task(id); if (!valid(id, generation)) return; applyTask(result); schedulePoll() }
    catch (error) { if (valid(id, generation)) taskError.value = errorMessage(error) }
  }, 900)
}
function applyTask(value: TaskSnapshot) {
  if (task.value?.id === value.id && value.revision < task.value.revision) return
  for (const job of value.jobs) { const key = `${job.source}:${job.sourceId}`; if (!firstSeen.has(key)) firstSeen.set(key, firstSeen.size) }
  task.value = { ...value, jobs: deduplicateJobs(value.jobs) }
  if (!firstSearchResult && allJobs.value.length) {
    firstSearchResult = true
    if (dual.value) selection.value.search = searchRows.value[0]?.representative.key || null
  }
  nextTick(measure)
}
async function search() {
  if (creating.value) return
  validation.value = ''
  if (!keyword.value.trim()) { validation.value = '请填写岗位关键词。'; document.getElementById('job-keyword')?.focus(); return }
  if (!city.value) { validation.value = '请选择支持的城市，可输入城市名称查找。'; document.getElementById('job-city')?.focus(); return }
  if (!selectedSources.value.length) { validation.value = '请至少选择一个搜索平台。'; document.getElementById('job-search-platform-BOSS')?.focus(); return }
  const previous = task.value?.id, generation = ++epoch, input: SearchInput = { keyword: keyword.value, cityId: city.value.id, sources: [...selectedSources.value], ...(recruitType.value ? { recruitType: recruitType.value } : {}) }
  searchIdentity++
  stopPolling(); if (previous) void jobSearch.stop(previous).catch(() => {})
  task.value = null; firstSeen.clear(); experienceOptions.value = []; educationOptions.value = []; details.value = {}; detailStates.value = {}; selection.value.search = null; focusKeys.search = null; firstSearchResult = false; clearFilters(); taskError.value = ''; notice.value = ''; creating.value = true; actionBusy.value = false
  try { localStorage.setItem('job-search:draft', JSON.stringify(input)) } catch { /* 存储不可用时仍可搜索。 */ }
  if (route.query.job) await router.replace({ query: {} })
  try {
    const result = await jobSearch.start(input)
    if (left || generation !== epoch) { void jobSearch.stop(result.id).catch(() => {}); return }
    applyTask(result); schedulePoll()
  } catch (error) { if (!left && generation === epoch) taskError.value = errorMessage(error) }
  finally { if (generation === epoch) creating.value = false }
}
async function taskAction(action: 'more' | 'retry', source?: JobSource): Promise<boolean> {
  if (!task.value || actionBusy.value || task.value.status === 'STOPPED' || (action === 'more' && (running.value || !canMore.value))) return false
  const id = task.value.id, generation = ++epoch; stopPolling(); actionBusy.value = true; taskError.value = ''
  try { const result = action === 'more' ? await jobSearch.more(id) : await jobSearch.retry(id, source!); if (!valid(id, generation)) return false; applyTask(result); schedulePoll(); return true }
  catch (error) { if (valid(id, generation)) taskError.value = errorMessage(error); return false }
  finally { if (valid(id, generation)) actionBusy.value = false }
}
async function goToPage(value: number) {
  if (value < 1 || value === currentPage.value || actionBusy.value || running.value) return
  if (value > totalPages.value) {
    if (!canMore.value) return
    if (await taskAction('more')) {
      await nextTick()
      currentPage.value = value
      if (!running.value && value > totalPages.value) currentPage.value = totalPages.value
    }
    return
  }
  currentPage.value = value
}
async function stopSearch() {
  if (!task.value) return
  const id = task.value.id, generation = ++epoch; stopPolling(); actionBusy.value = true; taskError.value = ''
  task.value = { ...task.value, status: 'STOPPED', sources: task.value.sources.map(source => ({ ...source, status: source.status === 'SEARCHING' ? 'STOPPED' : source.status })) }
  try { await jobSearch.stop(id) }
  catch (error) { if (valid(id, generation)) taskError.value = `停止请求未确认：${errorMessage(error)}；本页已停止接收结果，可重试停止。` }
  finally { if (valid(id, generation)) actionBusy.value = false }
}
async function ensureDetail(job: JobRecord, retry = false) {
  if (tab.value !== 'search' || !task.value || job.description?.trim() || detailStates.value[job.key]?.loading || (!retry && detailStates.value[job.key])) return
  const id = task.value.id, generation = searchIdentity, key = job.key
  const current = () => !left && generation === searchIdentity && task.value?.id === id
  detailStates.value[key] = { loading: true, error: '' }
  try {
    const result = await jobSearch.detail(id, key)
    if (!current()) return
    if (result.key !== key || result.source !== job.source || result.sourceId !== job.sourceId) throw new Error('岗位正文来源不一致，请重试。')
    details.value[key] = result
  } catch (error) { if (current()) detailStates.value[key] = { loading: false, error: errorMessage(error) } }
  finally { if (current() && detailStates.value[key]) detailStates.value[key]!.loading = false }
}
async function loadCities() {
  citiesLoading.value = true; citiesError.value = ''
  try {
    cities.value = await jobSearch.cities()
    try {
      const draft = JSON.parse(localStorage.getItem('job-search:draft') || 'null')
      if (draft) { keyword.value = typeof draft.keyword === 'string' ? draft.keyword : ''; cityInput.value = cities.value.find(item => item.id === draft.cityId)?.name || ''; recruitType.value = recruitTypes.some(item => item.value && item.value === draft.recruitType) ? draft.recruitType : ''; if (Array.isArray(draft.sources)) selectedSources.value = draft.sources.filter((source: JobSource) => jobSources.some(item => item.value === source)) }
    } catch { /* 无效条件不恢复。 */ }
  } catch (error) { citiesError.value = errorMessage(error) }
  finally { citiesLoading.value = false }
}
async function loadFavorites() {
  const generation = lifecycle; favoritesLoading.value = true; favoritesError.value = ''
  try { const result = await jobSearch.favorites(); if (generation !== lifecycle) return; favorites.value = result; favoritesReady.value = true
    if (!firstFavoriteResult && result.length) { firstFavoriteResult = true; if (dual.value) selection.value.favorites = favoriteRows.value[0]?.representative.key || null }
    restoreRouteSelection()
  } catch (error) { if (generation === lifecycle) favoritesError.value = errorMessage(error) }
  finally { if (generation === lifecycle) favoritesLoading.value = false }
}
async function lookup(keys: string[]) {
  if (!keys.length) return
  const generation = lifecycle
  for (const key of keys) linkStates.value[key] = 'loading'
  try {
    const result = await jobSearch.lookup(keys); if (generation !== lifecycle) return
    for (const key of keys) {
      if (Object.prototype.hasOwnProperty.call(result, key)) { links.value[key] = result[key] ?? null; linkStates.value[key] = 'ready' }
      else linkStates.value[key] = 'error'
    }
  } catch { if (generation === lifecycle) for (const key of keys) linkStates.value[key] = 'error' }
}
function favoriteFor(row: JobGroup) { return favorites.value.find(item => item.sources.some(source => row.sources.some(job => job.key === source.key))) }
function favoriteCount(row: JobGroup) { return row.sources.filter(job => favorites.value.some(item => item.sources.some(source => source.key === job.key))).length }
function favoriteLabel(row: JobGroup) { const count = favoriteCount(row); return favoriteBusy.value[row.id] ? '收藏中…' : count === row.sources.length ? `已收藏 ${count}/${row.sources.length} 来源` : count ? `已收藏 ${count}/${row.sources.length} 来源 · 补充收藏` : row.sources.length > 1 ? `收藏 ${row.sources.length} 个来源` : '收藏' }
async function favorite(row: JobGroup) {
  if (!task.value || !favoritesReady.value || favoriteBusy.value[row.id]) return
  const existing = favoriteFor(row), jobKeys = row.sources.filter(job => !favorites.value.some(item => item.sources.some(source => source.key === job.key))).map(job => job.key)
  if (!jobKeys.length) { if (existing) askCancel(existing); return }
  const generation = lifecycle; favoriteBusy.value[row.id] = true; favoriteErrors.value[row.id] = ''
  try { const result = await jobSearch.favorite({ taskId: task.value.id, jobKeys, ...(existing ? { favoriteId: existing.id } : {}) }); if (generation !== lifecycle) return
    const index = favorites.value.findIndex(item => item.id === result.id); if (index < 0) favorites.value.push(result); else favorites.value[index] = result
  } catch (error) { if (generation === lifecycle) favoriteErrors.value[row.id] = errorMessage(error) }
  finally { if (generation === lifecycle) favoriteBusy.value[row.id] = false }
}
function askCancel(item: Favorite) { cancelTarget.value = item; cancelError.value = '' }
async function removeFavorite() {
  if (!cancelTarget.value || cancelBusy.value) return
  const id = cancelTarget.value.id, index = favoriteRows.value.findIndex(row => row.id === id); cancelBusy.value = true; cancelError.value = ''
  try { await jobSearch.removeFavorite(id); favorites.value = favorites.value.filter(item => item.id !== id); cancelTarget.value = null
    if (selection.value.favorites && !favoriteRows.value.some(row => row.sources.some(job => job.key === selection.value.favorites))) { selection.value.favorites = null; if (tab.value === 'favorites' && route.query.job) await backToList() }
    await nextTick(); if (tab.value === 'favorites') { const row = favoriteRows.value[Math.min(index, favoriteRows.value.length - 1)]; if (row) Array.from(document.querySelectorAll<HTMLElement>('[data-job-select]')).find(item => item.dataset.jobSelect === row.representative.key)?.focus(); else document.getElementById('jobs-go-search')?.focus() }
  } catch (error) { cancelError.value = errorMessage(error) }
  finally { cancelBusy.value = false }
}
async function jdAction() {
  const job = selectedJob.value, row = selectedRow.value
  if (!job || !row || linkStates.value[job.key] !== 'ready') return
  focusKeys[tab.value] = row.representative.key
  const origin = { job: { ...job }, ...(tab.value === 'search' ? { taskId: task.value!.id } : { favoriteId: row.favorite!.id }) }
  await lookup([job.key])
  if (left || linkStates.value[job.key] !== 'ready') return
  const saved = links.value[job.key]
  if (saved) { await router.push({ path: '/materials', query: { kind: 'JD', materialId: saved.materialId } }); return }
  const name = job.company ? `${job.company}－${job.title}` : job.title, content = job.description || ''
  jdContext.value = { ...origin, initialName: name, initialContent: content }; jdName.value = name; jdContent.value = content; jdError.value = ''; jdOpen.value = true
}
function closeJd(open: boolean) {
  if (open || jdBusy.value) return
  if (jdContext.value && (jdName.value !== jdContext.value.initialName || jdContent.value !== jdContext.value.initialContent) && !window.confirm('存在尚未保存的修改，确定放弃修改并关闭？')) return
  jdOpen.value = false
}
async function saveJd() {
  const context = jdContext.value
  if (!context || jdBusy.value) return
  jdError.value = ''
  if (!jdName.value.trim() || jdName.value.length > 120) { jdError.value = jdName.value.length > 120 ? `名称超出 ${jdName.value.length - 120} 个字符，请修改后保存。` : '请填写 JD 名称。'; return }
  if (!jdContent.value.trim() || jdContent.value.length > 24000) { jdError.value = jdContent.value.length > 24000 ? `正文超出 ${jdContent.value.length - 24000} 个字符，请修改后保存。` : '请填写 JD 正文。'; return }
  jdBusy.value = true
  try {
    const input: SaveJdInput = { ...(context.taskId ? { taskId: context.taskId } : { favoriteId: context.favoriteId }), jobKey: context.job.key, name: jdName.value, content: jdContent.value }
    const result = await jobSearch.saveJd(input)
    links.value[context.job.key] = { ...result.source, materialId: result.materialId }; linkStates.value[context.job.key] = 'ready'; jdOpen.value = false; notice.value = '已保存到目标 JD，可通过“查看已保存 JD”打开。'
  } catch (error) { jdError.value = errorMessage(error) }
  finally { jdBusy.value = false }
}
const progressLabels: Record<SourceProgress['status'], string> = { SEARCHING: '搜索中', READY: '本批已获取', EMPTY: '本次没有岗位', FAILED: '暂不可用', ENDED: '已获取本次可用结果', LIMIT: '已达本次获取上限', STOPPED: '已停止' }
function progressText(progress: SourceProgress) { return `${progressLabels[progress.status]}${progress.status === 'SEARCHING' && !progress.count ? '' : ` · 已获取 ${progress.count} 条`}` }
const markPalette = ['#1D3B4F', '#5A2A27', '#173F3A', '#4A4218', '#33285A', '#233A52', '#2E433B'] as const
function companyTint(name?: string | null) {
  const text = (name || '岗位').trim()
  let hash = 0
  for (let i = 0; i < text.length; i++) hash = ((hash << 5) - hash + text.charCodeAt(i)) | 0
  return markPalette[Math.abs(hash) % markPalette.length]
}
function companyInitial(company?: string | null, title?: string | null) {
  const text = (company || title || '岗').trim()
  return Array.from(text)[0] || '岗'
}
function sourceStatusTone(status: SourceProgress['status']) {
  if (status === 'SEARCHING') return 'searching'
  if (status === 'FAILED') return 'failed'
  if (status === 'READY' || status === 'ENDED' || status === 'LIMIT') return 'ready'
  return 'muted'
}
function focusKeyword() { document.getElementById('job-keyword')?.focus() }
function openCityPicker() { if (suppressCityFocus.value) { suppressCityFocus.value = false; return }; if (!citiesLoading.value && !citiesError.value) { if (!cityOpen.value) cityActiveIndex.value = Math.max(0, filteredCities.value.findIndex(item => item.name === cityInput.value.trim())); cityOpen.value = true } }
function closeCityPicker() { cityOpen.value = false; cityActiveIndex.value = 0 }
function selectCity(value: { id: string; name: string }) { cityInput.value = value.name; closeCityPicker(); suppressCityFocus.value = true; nextTick(() => document.getElementById('job-city')?.focus()) }
function clearCity() { cityInput.value = ''; cityOpen.value = true; cityActiveIndex.value = 0; nextTick(() => document.getElementById('job-city')?.focus()) }
function cityInputChanged() { cityActiveIndex.value = 0; openCityPicker() }
function cityKeydown(event: KeyboardEvent) {
  if (event.key === 'Escape') { if (cityOpen.value) { event.preventDefault(); closeCityPicker() }; return }
  if (event.key === 'ArrowDown') { event.preventDefault(); openCityPicker(); if (filteredCities.value.length) cityActiveIndex.value = Math.min(cityActiveIndex.value + 1, filteredCities.value.length - 1); return }
  if (event.key === 'ArrowUp') { event.preventDefault(); openCityPicker(); if (filteredCities.value.length) cityActiveIndex.value = Math.max(cityActiveIndex.value - 1, 0); return }
  if (event.key === 'Enter' && cityOpen.value && filteredCities.value[cityActiveIndex.value]) { event.preventDefault(); selectCity(filteredCities.value[cityActiveIndex.value]!) }
}
function documentPointerDown(event: PointerEvent) { if (cityOpen.value && cityField.value && !cityField.value.contains(event.target as Node)) closeCityPicker() }
function focusDetail() { focusKeys[tab.value] = selectedRow.value?.representative.key || null; document.getElementById('job-detail-title')?.focus() }
function restoreRouteSelection() {
  const requested = typeof route.query.job === 'string' ? route.query.job : null
  if (requested && rows.value.some(row => row.sources.some(job => job.key === requested))) selection.value[tab.value] = requested
}
function beforeUnload(event: BeforeUnloadEvent) {
  if (jdOpen.value && jdContext.value && (jdName.value !== jdContext.value.initialName || jdContent.value !== jdContext.value.initialContent)) { event.preventDefault(); event.returnValue = '' }
}
function pageHide() {
  if (left || !task.value) return
  epoch++; searchIdentity++; stopPolling(); detailStates.value = {}
  task.value = { ...task.value, status: 'STOPPED', sources: task.value.sources.map(source => ({ ...source, status: source.status === 'SEARCHING' ? 'STOPPED' : source.status })) }
  void jobSearch.stop(task.value.id, true).catch(() => {})
}
function leave() { if (left) return; left = true; epoch++; lifecycle++; stopPolling(); if (task.value) void jobSearch.stop(task.value.id).catch(() => {}) }
onBeforeRouteLeave(() => { if (jdBusy.value) return false; if (jdOpen.value) { closeJd(false); if (jdOpen.value) return false } leave(); return true })
watch(linkKeys, keys => { const missing = keys.filter(key => !linkStates.value[key]); void lookup(missing) })
watch(allJobs, jobs => { experienceOptions.value = [...new Set([...experienceOptions.value, ...originalOptions(jobs, 'experienceText')])]; educationOptions.value = [...new Set([...educationOptions.value, ...originalOptions(jobs, 'educationText')])] }, { flush: 'sync' })
watch(() => selectedJob.value?.key, () => { if (selectedJob.value && tab.value === 'search') void ensureDetail(selectedJob.value) })
watch(searchRows, current => { if (selection.value.search && !current.some(row => row.sources.some(job => job.key === selection.value.search))) { selection.value.search = null; if (tab.value === 'search' && route.query.job) void backToList() } })
watch(rows, () => { if (!running.value && !canMore.value) currentPage.value = Math.min(currentPage.value, totalPages.value) })
watch(filters, () => { currentPage.value = 1 }, { deep: true })
watch(() => route.query, async (query, previous) => { tab.value = query.tab === 'favorites' ? 'favorites' : 'search'; restoreRouteSelection(); if (previous.job && !query.job) await restoreScroll(tab.value, true) })
watch(mobileDetail, showing => { if (!showing) nextTick(measure) })
onMounted(() => { measure(); if (typeof ResizeObserver !== 'undefined') { observer = new ResizeObserver(measure); if (page.value) observer.observe(page.value); if (workspace.value) observer.observe(workspace.value) } window.addEventListener('resize', measure); window.addEventListener('beforeunload', beforeUnload); window.addEventListener('pagehide', pageHide); document.addEventListener('pointerdown', documentPointerDown); void loadCities(); void loadFavorites() })
onBeforeUnmount(() => { leave(); observer?.disconnect(); window.removeEventListener('resize', measure); window.removeEventListener('beforeunload', beforeUnload); window.removeEventListener('pagehide', pageHide); document.removeEventListener('pointerdown', documentPointerDown) })
</script>

<template>
  <section ref="page" class="page job-search-page" :class="{ 'single-detail': mobileDetail }" aria-label="岗位搜索工作区">
    <template v-if="!mobileDetail">
      <header class="page-heading jobs-head">
        <div>
          <h1>岗位搜索</h1>
          <p>搜索目标岗位，按来源比较要求，收藏后保存为目标 JD。</p>
        </div>
        <div class="seg job-tabs" role="tablist" aria-label="岗位视图" @keydown="tabKey">
          <button
            v-for="item in ([{ id: 'search', label: '搜索职位' }, { id: 'favorites', label: '我的收藏' }] as const)"
            :id="`jobs-tab-${item.id}`"
            :key="item.id"
            type="button"
            class="job-tab"
            :class="{ active: tab === item.id }"
            role="tab"
            :aria-selected="tab === item.id"
            :tabindex="tab === item.id ? 0 : -1"
            @click="setTab(item.id)"
          >
            <span v-if="tab === item.id" class="seg-pill" aria-hidden="true" />
            <span>{{ item.label }}</span>
          </button>
        </div>
      </header>
      <Notice :message="notice" />
      <template v-if="tab === 'search'">
        <form id="job-search-form" class="plate search-plate job-search-form" @submit.prevent="search">
          <div class="job-search-fields">
            <div class="form-field">
              <label for="job-keyword">岗位关键词</label>
              <input id="job-keyword" v-model="keyword" placeholder="例如：AI应用 Agent 后端（空格或逗号分隔多个关键词聚合）" />
            </div>
            <div class="form-field recruit-type-field">
              <label for="job-recruit-type">招聘类型</label>
              <select id="job-recruit-type" v-model="recruitType">
                <option v-for="item in recruitTypes" :key="item.value || 'all'" :value="item.value">{{ item.label }}</option>
              </select>
            </div>
            <div ref="cityField" class="form-field city-field">
              <label for="job-city">城市</label>
              <div class="city-combobox">
                <input
                  id="job-city"
                  v-model="cityInput"
                  role="combobox"
                  aria-autocomplete="list"
                  aria-haspopup="listbox"
                  :aria-expanded="cityOpen"
                  aria-controls="job-city-options"
                  :aria-activedescendant="cityOpen && filteredCities[cityActiveIndex] ? `job-city-option-${filteredCities[cityActiveIndex].id}` : undefined"
                  autocomplete="off"
                  :disabled="citiesLoading || !!citiesError"
                  placeholder="输入或选择城市"
                  @focus="openCityPicker"
                  @input="cityInputChanged"
                  @keydown="cityKeydown"
                />
                <button v-if="cityInput" type="button" class="city-clear" aria-label="清除城市" @click="clearCity"><X :size="15" /></button>
                <button type="button" class="city-toggle" :aria-label="cityOpen ? '收起城市列表' : '展开城市列表'" :aria-expanded="cityOpen" :disabled="citiesLoading || !!citiesError" @click="cityOpen ? closeCityPicker() : openCityPicker()"><ChevronDown :size="16" aria-hidden="true" /></button>
              </div>
              <div v-if="cityOpen" id="job-city-options" class="city-menu" role="listbox" aria-label="支持的城市">
                <div class="city-menu-head"><span>选择工作城市</span><span>{{ filteredCities.length }} 个可选</span></div>
                <div v-if="!cityInput" class="city-quick">
                  <span>热门城市</span>
                  <div class="city-quick-list">
                    <button v-for="item in cityQuickPicks" :key="item.id" type="button" class="city-chip" :class="{ selected: item.name === cityInput }" @click="selectCity(item)">
                      {{ item.name }}<Check v-if="item.name === cityInput" :size="13" aria-hidden="true" />
                    </button>
                  </div>
                </div>
                <div v-if="filteredCities.length" class="city-options">
                  <button v-for="(item, index) in filteredCities" :id="`job-city-option-${item.id}`" :key="item.id" type="button" class="city-option" :class="{ active: index === cityActiveIndex, selected: item.name === cityInput }" role="option" :aria-selected="item.name === cityInput" @mouseenter="cityActiveIndex = index" @click="selectCity(item)">
                    <span>{{ item.name }}</span><Check v-if="item.name === cityInput" :size="16" aria-hidden="true" />
                  </button>
                </div>
                <p v-else class="city-empty">没有匹配的城市，请换一个关键词。</p>
                <p class="city-menu-foot">仅支持列表中的城市，共 {{ cities.length }} 个。</p>
              </div>
            </div>
            <button class="btn btn-ink search-submit" :disabled="creating || citiesLoading || !!citiesError">
              <Search :size="16" aria-hidden="true" />{{ creating ? '正在发起…' : running ? '搜索新条件' : '开始搜索' }}
            </button>
          </div>
          <div v-if="parsedKeywords.length >= 2" class="keyword-chips" aria-label="已识别的聚合关键词">
            <span class="keyword-chips-label">将聚合 {{ parsedKeywords.length }} 个关键词：</span>
            <button v-for="term in parsedKeywords" :key="term" type="button" class="keyword-chip" :aria-label="`移除关键词：${term}`" @click="removeKeywordToken(term)">
              {{ term }}<X :size="12" aria-hidden="true" />
            </button>
          </div>
          <div class="position-tag-bar" role="group" aria-label="常用职位标签">
            <span class="keyword-chips-label">常用职位标签</span>
            <button v-for="tag in codefatherPositionTags" :key="tag" type="button" class="city-chip tag-chip" :class="{ selected: hasKeywordTag(tag) }" :aria-pressed="hasKeywordTag(tag)" @click="toggleKeywordTag(tag)">
              {{ tag }}<Check v-if="hasKeywordTag(tag)" :size="13" aria-hidden="true" />
            </button>
          </div>
          <fieldset class="source-checks">
            <legend>搜索平台</legend>
            <label v-for="source in jobSources" :key="source.value" class="platform-pill" :class="{ checked: selectedSources.includes(source.value) }">
              <input :id="`job-search-platform-${source.value}`" v-model="selectedSources" type="checkbox" :value="source.value" />
              <span>{{ source.label }}</span>
            </label>
          </fieldset>
          <Notice :message="validation" kind="error" />
          <LoadingState v-if="citiesLoading" label="正在读取支持的城市…" />
          <div v-if="citiesError" class="inline-retry">
            <Notice :message="citiesError" kind="error" />
            <button type="button" class="text-link" @click.prevent="loadCities">重新读取城市</button>
          </div>
        </form>

        <div v-if="task" class="search-status-strip">
          <p class="search-runbar">
            <strong>本次：{{ task.keyword }}／{{ task.cityName }}<template v-if="task.recruitType">／{{ recruitTypeLabel(task.recruitType) }}</template></strong>
            <span v-if="changed" class="runbar-changed">条件已修改，点击搜索后生效</span>
            <span v-if="task.status === 'STOPPED'" class="runbar-stopped">已停止，保留已取得结果</span>
            <button v-if="running || taskError.startsWith('停止请求未确认')" type="button" class="btn btn-glass btn-sm runbar-stop" :disabled="actionBusy" @click="stopSearch">停止本次搜索</button>
          </p>
          <div class="source-progress" aria-live="polite" aria-label="来源进度">
            <div v-for="progress in task.sources" :key="progress.source" class="source-progress-item">
              <i class="status-dot" :class="`dot-${sourceStatusTone(progress.status)}`" aria-hidden="true" />
              <strong>{{ sourceLabel(progress.source) }}</strong>
              <span class="mono">{{ progressText(progress) }}</span>
              <span v-if="progress.errorMessage" class="source-error">{{ progress.errorMessage }}</span>
              <button v-if="progress.status === 'FAILED' && task.status !== 'STOPPED'" type="button" class="text-link" :disabled="actionBusy" @click="taskAction('retry', progress.source)">重试{{ sourceLabel(progress.source) }}</button>
            </div>
          </div>
        </div>
        <Notice :message="taskError" kind="error" />
        <button v-if="taskError && running" type="button" class="text-link retry-poll" @click="taskError = ''; schedulePoll()">重试读取进度</button>

        <section v-if="task && allJobs.length" class="plate filters-plate job-filters-section" aria-label="筛选已获取结果">
          <div class="filter-heading">
            <strong class="filter-title"><SlidersHorizontal :size="15" aria-hidden="true" />筛选已获取结果</strong>
            <button type="button" class="text-link mobile-filter-toggle" :aria-expanded="filtersOpen" @click="filtersOpen = !filtersOpen">筛选（{{ filterCount }}）</button>
            <span class="muted tiny">仅作用于本次已获取结果</span>
            <button type="button" class="text-link clear-filters-btn" @click="clearFilters">清除筛选</button>
          </div>
          <div class="job-filters" :class="{ expanded: filtersOpen }">
            <div class="filter-field">
              <label for="job-source-filter">结果来源</label>
              <select id="job-source-filter" v-model="filters.source">
                <option value="">全部已搜索来源</option>
                <option v-for="source in task.sources" :key="source.source" :value="source.source">{{ sourceLabel(source.source) }}</option>
              </select>
            </div>
            <div class="filter-field">
              <label for="job-type">岗位类型</label>
              <select id="job-type" v-model="filters.jobType">
                <option value="">全部</option>
                <option v-for="type in jobTypes" :key="type.value" :value="type.value">{{ type.label }}</option>
              </select>
              <label class="check-label"><input id="job-unknown-type" v-model="filters.unknownJobType" type="checkbox" />保留未知类型</label>
            </div>
            <div class="filter-field salary-filter">
              <label for="job-salary-filter">月薪（k／月）</label>
              <details id="job-salary-filter">
                <summary class="num">{{ filters.minK ?? '不限' }}～{{ filters.maxK ?? '不限' }}</summary>
                <div class="salary-inputs">
                  <label>下限<input v-model="salaryMin" aria-label="最低月薪" inputmode="decimal" @blur="commitSalary" @keydown.enter.prevent="commitSalary" /></label>
                  <label>上限<input v-model="salaryMax" aria-label="最高月薪" inputmode="decimal" @blur="commitSalary" @keydown.enter.prevent="commitSalary" /></label>
                </div>
              </details>
              <label class="check-label"><input v-model="filters.unknownSalary" type="checkbox" />保留未知／面议</label>
            </div>
            <div class="filter-field">
              <label for="job-experience">经验要求</label>
              <select id="job-experience" v-model="filters.experience">
                <option value="">全部</option>
                <option v-for="value in experienceOptions" :key="value">{{ value }}</option>
              </select>
              <label class="check-label"><input v-model="filters.unknownExperience" type="checkbox" />保留未知经验</label>
            </div>
            <div class="filter-field">
              <label for="job-education">学历要求</label>
              <select id="job-education" v-model="filters.education">
                <option value="">全部</option>
                <option v-for="value in educationOptions" :key="value">{{ value }}</option>
              </select>
              <label class="check-label"><input v-model="filters.unknownEducation" type="checkbox" />保留未知学历</label>
            </div>
          </div>
          <Notice :message="salaryError" kind="error" />
          <p v-if="filtersOpen" class="tiny muted filter-note">未知表示未获取或无法可靠解释；原文明确“不限”是已知要求。岗位类型只有来源明确标注或文本足够明确时才归类。</p>
          <p v-if="filterCount" class="filter-summary">已设 {{ filterCount }} 项条件：{{ filters.source ? sourceLabel(filters.source) : '全部来源' }}；类型 {{ filters.jobType ? jobTypeLabel(filters.jobType) : '全部' }}；月薪 {{ filters.minK ?? '不限' }}～{{ filters.maxK ?? '不限' }}k；经验 {{ filters.experience || '全部' }}；学历 {{ filters.education || '全部' }}</p>
        </section>
      </template>
      <template v-else>
        <p class="favorites-intro">保存的是收藏时已获取的内容，不自动同步原站。</p>
        <Notice v-if="running" message="搜索仍在进行，切回搜索职位即可查看进度。">
          <button type="button" class="text-link" :disabled="actionBusy" @click="stopSearch">停止本次搜索</button>
        </Notice>
        <LoadingState v-if="favoritesLoading" label="正在读取本机收藏…" />
        <Notice :message="favoritesError" kind="error" />
        <button v-if="favoritesError" type="button" class="text-link" @click="loadFavorites">重新读取收藏</button>
      </template>
    </template>

    <Notice v-if="tab === 'search' && favoritesError" message="收藏状态暂不可用，请重新读取后操作。" kind="warning">
      <button type="button" class="text-link" @click="loadFavorites">重新读取收藏</button>
    </Notice>

    <div ref="workspace" class="job-workspace" :class="{ dual: dual && rows.length, 'show-detail': mobileDetail }" :style="dual && rows.length ? { height: `${workspaceHeight}px` } : undefined">
      <section v-show="!mobileDetail" ref="list" class="job-list-pane" aria-label="岗位列表">
        <div v-if="rows.length || (tab === 'search' && allJobs.length)" class="results-bar">
          <p class="results-count num">显示 {{ rows.length }} 个岗位<span v-if="tab === 'search'">／已获取 {{ allJobs.length }} 条来源岗位</span></p>
          <button v-if="dual && selectedJob" type="button" class="text-link detail-jump" @click="focusDetail">转到岗位详情</button>
        </div>
        <LoadingState v-if="tab === 'search' && (creating || (running && !allJobs.length))" label="正在逐站搜索，已返回的岗位将陆续显示…" />
        <div v-else-if="tab === 'search' && !task && !taskError" class="plate state-plate">
          <EmptyState title="输入岗位关键词和城市，搜索所选平台">
            <button type="button" class="btn btn-glass" @click="focusKeyword">开始设置</button>
          </EmptyState>
        </div>
        <div v-else-if="tab === 'search' && task && !allJobs.length" class="plate state-plate">
          <EmptyState :title="task.sources.every(source => source.status === 'FAILED') ? '本次搜索未能取得结果' : task.status === 'STOPPED' ? '已停止，尚未取得岗位' : task.sources.some(source => source.status === 'FAILED') ? '部分来源未完成，本次范围不完整' : '所选平台本次未找到岗位'" description="可修改条件重新搜索；失败来源可在上方单独重试。" />
        </div>
        <div v-else-if="tab === 'search' && allJobs.length && !rows.length" class="plate state-plate">
          <EmptyState title="当前筛选无匹配">
            <button type="button" class="btn btn-glass" @click="clearFilters">清除筛选</button>
          </EmptyState>
        </div>
        <div v-else-if="tab === 'favorites' && !favoritesLoading && !favoritesError && !rows.length" class="plate state-plate">
          <EmptyState title="还没有收藏的岗位">
            <button id="jobs-go-search" type="button" class="btn btn-glass" @click="setTab('search')">去搜索</button>
          </EmptyState>
        </div>

        <div v-if="pagedRows.length" class="job-cards" role="list">
          <article
            v-for="row in pagedRows"
            :key="row.id"
            class="job-row"
            :class="{ selected: row.sources.some(job => job.key === selectedKey), plate: row.sources.some(job => job.key === selectedKey) }"
            role="listitem"
          >
            <button type="button" class="job-row-main" :data-job-select="row.representative.key" @click="choose(row)">
              <i class="mark" :style="{ '--tint': companyTint(row.representative.company || row.representative.title) }" aria-hidden="true">{{ companyInitial(row.representative.company, row.representative.title) }}</i>
              <div class="job-card-body">
                <div class="job-card-top">
                  <strong class="job-card-title">{{ row.representative.title || '岗位名称未获取' }}</strong>
                  <span class="job-card-salary num">{{ row.representative.salaryText || '薪资未知' }}</span>
                </div>
                <p class="job-card-company">
                  <span>{{ row.representative.company || '公司未知' }}</span>
                  <span class="meta-sep" aria-hidden="true">·</span>
                  <span>{{ row.representative.city || '城市未知' }}<template v-if="row.representative.location && row.representative.location !== row.representative.city"> {{ row.representative.location }}</template></span>
                </p>
                <p class="job-card-meta">
                  <span>{{ jobTypeLabel(row.representative.jobType) }}</span>
                  <span class="meta-sep" aria-hidden="true">·</span>
                  <span>{{ row.representative.experienceText || '经验未知' }}</span>
                  <span class="meta-sep" aria-hidden="true">·</span>
                  <span>{{ row.representative.educationText || '学历未知' }}</span>
                  <template v-if="row.representative.salaryMonths">
                    <span class="meta-sep" aria-hidden="true">·</span>
                    <span class="num">{{ row.representative.salaryMonths }} 薪</span>
                  </template>
                </p>
                <div class="job-card-foot">
                  <span class="job-tag source-tag">{{ sourceLabel(row.representative.source) }}</span>
                  <span class="job-source-note">{{ sourceLabel(row.representative.source) }}概要 · 共 {{ row.sources.length }} 个来源</span>
                  <span v-if="sourceDifference(row.sources)" class="source-difference">信息有差异</span>
                  <span class="job-time mono">{{ dateTime(row.representative.fetchedAt) }}</span>
                  <span v-if="row.favorite" class="job-time mono">首次收藏 {{ dateTime(row.favorite.createdAt) }}</span>
                </div>
              </div>
            </button>
            <div class="job-row-actions">
              <button v-if="!row.favorite" type="button" data-job-favorite class="btn btn-ghost btn-sm" :disabled="favoriteBusy[row.id] || !favoritesReady" :aria-label="`${favoriteLabel(row)}：${row.representative.title}`" @click="favorite(row)">
                <Bookmark :size="14" aria-hidden="true" />{{ favoriteLabel(row) }}
              </button>
              <button v-if="row.favorite || favoriteFor(row)" type="button" data-cancel-favorite class="text-link cancel-fav-link" :aria-label="`取消收藏：${row.representative.title}`" @click="askCancel(row.favorite || favoriteFor(row)!)">取消收藏</button>
            </div>
            <Notice :message="favoriteErrors[row.id]" kind="error" />
          </article>
        </div>

        <footer v-if="rows.length" class="results-footer">
          <div class="pagination-summary num">第 {{ pageStart }}-{{ pageEnd }} 条／共 {{ rows.length }} 条岗位<span v-if="tab === 'search'"> · 已获取 {{ allJobs.length }} 条来源岗位</span></div>
          <nav v-if="totalPages > 1 || canMore" class="pagination" aria-label="岗位结果分页">
            <button type="button" class="pagination-arrow" :disabled="currentPage === 1 || actionBusy" aria-label="上一页" @click="goToPage(currentPage - 1)">‹</button>
            <div class="pagination-pages">
              <template v-for="(item, index) in paginationItems" :key="`${item}-${index}`">
                <span v-if="item === 'ellipsis'" class="pagination-ellipsis" aria-hidden="true">…</span>
                <button v-else type="button" class="pagination-page num" :class="{ active: item === currentPage }" :aria-current="item === currentPage ? 'page' : undefined" :data-pagination-page="item" @click="goToPage(item)">{{ item }}</button>
              </template>
            </div>
            <button type="button" class="pagination-arrow" :disabled="actionBusy || running || (currentPage >= totalPages && !canMore)" aria-label="下一页" @click="goToPage(currentPage + 1)">›</button>
          </nav>
          <p class="tiny muted">{{ task?.status === 'STOPPED' ? '已停止；保留当前已取得结果。' : task?.sources.some(source => source.status === 'LIMIT') ? '部分来源已达本次获取上限，每站最多 100 条。' : canMore ? '下一页将继续获取后续岗位。' : '已获取本次可用结果。' }}</p>
        </footer>
      </section>

      <section v-if="selectedJob && (dual || mobileDetail)" ref="detail" data-job-detail class="plate job-detail" aria-labelledby="job-detail-title">
        <button v-if="!dual" type="button" class="btn btn-glass btn-sm back-list" @click="backToList">
          <ArrowLeft :size="15" aria-hidden="true" />返回列表
        </button>
        <header class="detail-head">
          <i class="mark detail-mark" :style="{ '--tint': companyTint(selectedJob.company || selectedJob.title) }" aria-hidden="true">{{ companyInitial(selectedJob.company, selectedJob.title) }}</i>
          <div class="detail-head-main">
            <h2 id="job-detail-title" tabindex="-1">{{ selectedJob.title }}</h2>
            <p class="detail-company">
              <span>{{ selectedJob.company || '公司未知' }}</span>
              <span class="meta-sep" aria-hidden="true">·</span>
              <span>{{ selectedJob.location || selectedJob.city || '地点未知' }}</span>
              <span class="detail-salary num">{{ selectedJob.salaryText || '薪资未知' }}<template v-if="selectedJob.salaryMonths"> · {{ selectedJob.salaryMonths }} 薪</template></span>
            </p>
          </div>
        </header>

        <div class="detail-sticky">
          <div class="detail-sources" role="group" aria-label="岗位来源">
            <button v-for="job in selectedRow!.sources" :key="job.key" type="button" class="source-pill" :aria-pressed="job.key === selectedKey" @click="chooseSource(job.key)">
              {{ sourceLabel(job.source) }}<span v-if="tab === 'search' && !matchesJob(job, filters)">（未匹配当前筛选）</span>
            </button>
          </div>
          <div class="detail-actions">
            <button v-if="tab === 'search'" type="button" class="btn btn-glass" :disabled="favoriteBusy[selectedRow!.id] || !favoritesReady" @click="favorite(selectedRow!)">
              <Bookmark :size="15" aria-hidden="true" />{{ favoriteLabel(selectedRow!) }}
            </button>
            <button v-else type="button" class="btn btn-glass" @click="askCancel(selectedRow!.favorite!)">取消收藏</button>
            <button v-if="currentLinkState === 'ready'" type="button" class="btn btn-ink" @click="jdAction">{{ links[selectedJob.key] ? '查看已保存 JD' : '保存 JD' }}</button>
            <span v-else-if="currentLinkState === 'loading'" class="muted tiny" role="status">正在读取保存状态…</span>
            <span v-else class="source-error tiny">保存状态暂不可用 <button type="button" class="text-link" @click="lookup([selectedJob.key])">重试保存状态</button></span>
          </div>
        </div>

        <Notice :message="favoriteErrors[selectedRow!.id]" kind="error" />
        <p v-if="tab === 'search' && !matchesJob(selectedJob, filters)" class="source-diff-banner">当前来源未匹配当前筛选，保留阅读。</p>
        <details v-if="sourceDifference(selectedRow!.sources)" class="source-comparison">
          <summary>来源信息有差异 · 查看来源差异</summary>
          <p v-for="job in selectedRow!.sources" :key="job.key">{{ sourceLabel(job.source) }}：{{ jobTypeLabel(job.jobType) }}；{{ job.salaryText || '薪资未知' }}；{{ job.experienceText || '经验未知' }}；{{ job.educationText || '学历未知' }}</p>
        </details>

        <dl class="detail-facts">
          <div><dt>岗位类型</dt><dd>{{ jobTypeLabel(selectedJob.jobType) }}</dd></div>
          <div><dt>薪资原文</dt><dd class="num">{{ selectedJob.salaryText || '薪资未知' }}<span v-if="selectedJob.salaryMonths"> · {{ selectedJob.salaryMonths }} 薪</span></dd></div>
          <div><dt>地点</dt><dd>{{ selectedJob.location || selectedJob.city || '地点未知' }}</dd></div>
          <div><dt>经验要求</dt><dd>{{ selectedJob.experienceText || '经验未知' }}</dd></div>
          <div><dt>学历要求</dt><dd>{{ selectedJob.educationText || '学历未知' }}</dd></div>
        </dl>

        <div class="detail-times">
          <p>来源：{{ sourceLabel(selectedJob.source) }} · 获取 <span class="mono">{{ dateTime(selectedJob.fetchedAt) }}</span></p>
          <p v-if="selectedJob.detailFetchedAt">正文获取 <span class="mono">{{ dateTime(selectedJob.detailFetchedAt) }}</span></p>
          <p v-if="selectedJob.publishedAt">发布时间 <span class="mono">{{ selectedJob.publishedAt }}</span></p>
          <p v-if="selectedJob.savedAt">此来源收藏于 <span class="mono">{{ dateTime(selectedJob.savedAt) }}</span></p>
          <a v-if="selectedJob.url" class="text-link origin-link" :href="selectedJob.url" target="_blank" rel="noopener noreferrer">查看原岗位（新标签打开）<ExternalLink :size="14" aria-hidden="true" /></a>
          <span v-else class="muted">原链接未获取</span>
        </div>

        <div class="detail-body">
          <LoadingState v-if="tab === 'search' && currentDetailState?.loading" label="正在读取当前来源正文…" />
          <template v-else-if="tab === 'search' && currentDetailState?.error">
            <Notice :message="currentDetailState.error" kind="error" />
            <button type="button" class="btn btn-glass" @click="ensureDetail(selectedJob, true)">重试正文</button>
          </template>
          <pre v-if="selectedJob.description" class="job-description">{{ selectedJob.description }}</pre>
          <p v-else-if="!currentDetailState?.loading" class="detail-missing">{{ tab === 'favorites' ? '收藏时未获取正文' : '未获取岗位正文' }}，可查看原岗位，或在保存 JD 时手工补充。</p>
          <button v-if="tab === 'search' && !selectedJob.description && !currentDetailState?.loading && !currentDetailState?.error" type="button" class="btn btn-glass detail-retry-btn" @click="ensureDetail(selectedJob, true)">重新读取正文</button>
        </div>
      </section>

      <div v-else-if="dual && rows.length" class="plate state-plate detail-empty-plate">
        <EmptyState title="选择一个岗位查看详情" />
      </div>
      <div v-else-if="mobileDetail && !selectedJob && !favoritesLoading" class="plate state-plate">
        <EmptyState title="本次岗位上下文已结束" description="重新搜索后可查看岗位；收藏可从“我的收藏”重新打开。">
          <button type="button" class="btn btn-glass" @click="backToList">返回列表</button>
        </EmptyState>
      </div>
    </div>

    <Modal :open="!!cancelTarget" title="取消收藏" description="取消后无法恢复收藏时的快照。" :busy="cancelBusy" @update:open="value => { if (!value && !cancelBusy) cancelTarget = null }">
      <p class="modal-lead">将移除这条收藏及其中 {{ cancelTarget?.sources.length }} 个来源快照，已保存 JD 保留。</p>
      <Notice :message="cancelError" kind="error" />
      <div class="dialog-actions">
        <button type="button" class="btn btn-glass" :disabled="cancelBusy" @click="cancelTarget = null">保留收藏</button>
        <button type="button" class="btn btn-danger" :disabled="cancelBusy" @click="removeFavorite">{{ cancelBusy ? '正在取消…' : '确认取消收藏' }}</button>
      </div>
    </Modal>

    <Modal :open="jdOpen" variant="drawer" title="保存目标 JD" description="预览当前来源；修改正文后仍保留原来源信息。" :busy="jdBusy" @update:open="closeJd">
      <form id="job-jd-form" class="job-jd-form" @submit.prevent="saveJd">
        <p v-if="jdContext" class="jd-origin">{{ sourceLabel(jdContext.job.source) }} · {{ jdContext.job.title }} · 获取 <span class="mono">{{ dateTime(jdContext.job.fetchedAt) }}</span></p>
        <div class="form-field">
          <label for="job-jd-name">JD 名称（必填）</label>
          <input id="job-jd-name" v-model="jdName" :disabled="jdBusy" aria-describedby="jd-name-count" />
          <p id="jd-name-count" class="form-help mono">{{ jdName.length }} / 120 字符<span v-if="jdName.length > 120" class="source-error">，超出 {{ jdName.length - 120 }} 个字符</span></p>
        </div>
        <div class="form-field">
          <label for="job-jd-content">岗位正文（必填）</label>
          <textarea id="job-jd-content" v-model="jdContent" :disabled="jdBusy" rows="18" aria-describedby="jd-content-count" />
          <p id="jd-content-count" class="form-help mono">{{ jdContent.length }} / 24,000 字符<span v-if="jdContent.length > 24000" class="source-error">，超出 {{ jdContent.length - 24000 }} 个字符</span></p>
          <p v-if="!jdContext?.initialContent" class="form-help">未获取岗位正文，请补充后保存。</p>
        </div>
        <Notice :message="jdError" kind="error" />
      </form>
      <template #footer>
        <div class="dialog-actions jd-drawer-actions">
          <button type="button" class="btn btn-glass" :disabled="jdBusy" @click="closeJd(false)">取消</button>
          <button type="submit" form="job-jd-form" class="btn btn-ink" :disabled="jdBusy">{{ jdBusy ? '正在保存…' : '保存到资料库' }}</button>
        </div>
      </template>
    </Modal>
  </section>
</template>

<style scoped>
.job-search-page { max-width: 1440px; font-size: 14px; }
.jobs-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 20px;
  flex-wrap: wrap;
  margin-bottom: 22px;
}
.jobs-head h1 { font-size: 32px; line-height: 1.25; letter-spacing: -0.02em; }
.jobs-head p { margin-top: 6px; color: var(--ink-2); font-size: 14.5px; }
.job-tabs { flex-shrink: 0; }
.job-tab { min-height: 36px; padding: 6px 18px; }
.job-tab[aria-selected="true"] { color: var(--ink); font-weight: 600; }

/* 搜索条件玻璃工作台 */
.search-plate { padding: 20px 22px 18px; margin-bottom: 16px; position: relative; z-index: 6; }
.job-search-fields {
  display: grid;
  grid-template-columns: minmax(0, 1.3fr) minmax(140px, 168px) minmax(190px, 236px) auto;
  gap: 12px;
  align-items: end;
}
.job-search-fields .form-field { margin: 0; }
.job-search-fields label { margin-bottom: 6px; font-size: 12.5px; color: var(--ink-2); }
.search-submit { min-height: 42px; padding-inline: 22px; }
.city-field { position: relative; z-index: 12; }
.city-combobox { position: relative; }
.city-combobox input { padding-right: 68px; }
.city-toggle, .city-clear {
  position: absolute;
  top: 50%;
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  padding: 0;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: var(--ink-3);
  transform: translateY(-50%);
  transition: background 0.15s, color 0.15s;
}
.city-toggle { right: 5px; }
.city-clear { right: 34px; }
.city-toggle:hover, .city-clear:hover { color: var(--ink); background: rgba(30, 52, 72, 0.07); }
.city-toggle:disabled { opacity: 0.5; }
.city-menu {
  position: absolute;
  top: calc(100% + 8px);
  right: 0;
  left: 0;
  z-index: 30;
  overflow: hidden;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(22px) saturate(1.3);
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.09),
    0 22px 44px -18px rgba(20, 40, 60, 0.34);
}
.city-menu-head {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 11px 14px;
  border-bottom: 1px solid var(--line);
  color: var(--ink-2);
  font-size: 12px;
  font-weight: 550;
}
.city-menu-head span:last-child { color: var(--ink-3); font-weight: 400; }
.city-quick { padding: 10px 14px; border-bottom: 1px solid var(--line); }
.city-quick > span { display: block; margin-bottom: 8px; color: var(--ink-3); font-size: 12px; }
.city-quick-list { display: flex; flex-wrap: wrap; gap: 6px; }
.city-chip {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  min-height: 28px;
  padding: 3px 10px;
  border: 1px solid rgba(30, 52, 72, 0.1);
  border-radius: 99px;
  background: rgba(255, 255, 255, 0.72);
  color: var(--ink-2);
  font-size: 12.5px;
  transition: background 0.15s, border-color 0.15s, color 0.15s, box-shadow 0.15s;
}
.city-chip:hover {
  background: #fff;
  border-color: rgba(30, 52, 72, 0.22);
  color: var(--ink);
}
.city-chip.selected {
  border-color: rgba(29, 111, 168, 0.35);
  background: var(--accent-soft);
  color: var(--accent-ink);
  font-weight: 550;
}
.city-options { max-height: 220px; overflow-y: auto; padding: 6px; }
.city-option {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  min-height: 36px;
  padding: 7px 10px;
  border: 0;
  border-radius: 10px;
  background: transparent;
  color: var(--ink);
  text-align: left;
  transition: background 0.12s, color 0.12s;
}
.city-option:hover, .city-option.active { background: var(--accent-soft); color: var(--accent-ink); }
.city-option.selected { font-weight: 600; }
.city-empty { padding: 16px 14px; color: var(--ink-3); font-size: 13px; }
.city-menu-foot { padding: 8px 14px 10px; border-top: 1px solid var(--line); color: var(--ink-3); font-size: 12px; }

.keyword-chips, .position-tag-bar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 8px;
  margin-top: 12px;
}
.keyword-chips-label { color: var(--ink-3); font-size: 12px; margin-right: 2px; }
.keyword-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 26px;
  padding: 2px 10px;
  border: 1px solid rgba(29, 111, 168, 0.32);
  border-radius: 99px;
  background: var(--accent-soft);
  color: var(--accent-ink);
  font-size: 12px;
  font-weight: 500;
}
.keyword-chip:hover { background: rgba(70, 163, 228, 0.2); }

.source-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 10px;
  align-items: center;
  margin: 14px 0 0;
  padding: 12px 0 0;
  border: 0;
  border-top: 1px solid var(--line);
}
.source-checks legend {
  float: left;
  margin-right: 10px;
  font-size: 12px;
  font-weight: 550;
  color: var(--ink-3);
  line-height: 32px;
}
.platform-pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 32px;
  padding: 4px 12px;
  margin: 0;
  border-radius: 99px;
  border: 1px solid rgba(30, 52, 72, 0.1);
  background: rgba(255, 255, 255, 0.62);
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  cursor: pointer;
  transition: background 0.15s, border-color 0.15s, color 0.15s;
}
.platform-pill:hover { background: rgba(255, 255, 255, 0.9); color: var(--ink); }
.platform-pill.checked {
  background: #fff;
  border-color: rgba(20, 26, 33, 0.18);
  color: var(--ink);
  box-shadow: 0 2px 6px -4px rgba(20, 40, 60, 0.25);
}
.source-checks input[type="checkbox"], .check-label input[type="checkbox"] {
  flex: 0 0 15px;
  width: 15px;
  height: 15px;
  margin: 0;
  padding: 0;
  accent-color: var(--ink);
  box-shadow: none;
}
.inline-retry { margin-top: 12px; }
.search-plate :deep(.notice) { margin-top: 12px; margin-bottom: 0; }
.search-plate :deep(.loading-state) { margin-top: 12px; min-height: 64px; padding: 14px; }

/* 运行状态条与来源进度 */
.search-status-strip {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 12px 18px;
  margin-bottom: 14px;
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.56);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.7), 0 0 0 1px rgba(30, 52, 72, 0.06);
  backdrop-filter: blur(14px);
}
.search-runbar {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 14px;
  font-size: 13.5px;
}
.search-runbar strong { font-weight: 600; color: var(--ink); }
.runbar-changed {
  padding: 2px 10px;
  border-radius: 99px;
  background: var(--warning-soft);
  color: var(--warning);
  font-size: 12px;
  font-weight: 550;
}
.runbar-stopped { color: var(--ink-3); font-size: 12.5px; }
.runbar-stop { margin-left: auto; }
.source-progress {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  padding-top: 8px;
  border-top: 1px solid var(--line);
  font-size: 12.5px;
}
.source-progress-item {
  display: inline-flex;
  flex-wrap: wrap;
  gap: 6px 8px;
  align-items: center;
}
.source-progress-item strong { font-weight: 600; color: var(--ink); }
.source-progress-item span { color: var(--ink-3); }
.status-dot { width: 7px; height: 7px; border-radius: 50%; flex: none; background: var(--ink-3); }
.dot-ready { background: var(--f2); }
.dot-failed { background: var(--f0); }
.dot-searching { background: var(--f3); animation: pulse-dot 1.2s ease-in-out infinite; }
@keyframes pulse-dot { 0%, 100% { opacity: 1; transform: scale(1); } 50% { opacity: 0.4; transform: scale(0.8); } }
.source-error, .source-progress-item .source-error { color: var(--danger); }
.retry-poll { margin-bottom: 12px; }

/* 已获取结果筛选玻璃条 */
.filters-plate { padding: 14px 18px 16px; margin-bottom: 18px; position: relative; z-index: 4; }
.filter-heading {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px 14px;
  margin-bottom: 12px;
}
.filter-title {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--ink);
}
.clear-filters-btn { margin-left: auto; font-size: 12.5px; }
.job-filters {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 14px;
  align-items: start;
}
.filter-field { min-width: 0; }
.filter-field > label:first-child {
  display: block;
  min-height: 20px;
  margin-bottom: 6px;
  font-size: 12px;
  font-weight: 550;
  color: var(--ink-3);
}
.filter-field > select,
.salary-filter details > summary {
  min-height: 40px;
  height: 40px;
  display: flex;
  align-items: center;
  padding: 0 12px;
  font-size: 13.5px;
  border: 1px solid rgba(30, 52, 72, 0.14);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.82);
}
.salary-filter details { margin: 0; position: relative; }
.salary-filter details > summary {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  cursor: pointer;
}
.salary-inputs {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  margin-top: 8px;
  padding: 10px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.94);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.08), 0 10px 24px -14px rgba(20, 40, 60, 0.3);
}
.salary-inputs label { min-width: 0; font-size: 11.5px; margin: 0; color: var(--ink-3); }
.salary-inputs input { margin-top: 4px; padding: 6px 8px; font-size: 13px; }
.check-label {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 30px;
  margin: 6px 0 0;
  font-size: 12px;
  font-weight: 400;
  color: var(--ink-2);
  cursor: pointer;
}
.filter-note { margin-top: 10px; }
.filter-summary {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-2);
  overflow-wrap: anywhere;
}
.mobile-filter-toggle { display: none; }
.favorites-intro { color: var(--ink-2); font-size: 13.5px; margin-bottom: 14px; }

/* 双栏选岗工作台 */
.job-workspace { min-width: 0; margin-top: 8px; }
.job-workspace.dual {
  display: grid;
  grid-template-columns: minmax(360px, 430px) minmax(0, 1fr);
  gap: 24px;
  align-items: stretch;
}
.job-list-pane { min-width: 0; }
.dual .job-list-pane {
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
  padding: 2px 10px 18px 4px;
}
.results-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 4px 6px 12px;
}
.results-count { font-size: 12.5px; color: var(--ink-3); margin: 0; }
.detail-jump { font-size: 12.5px; }
.state-plate { padding: 24px; }
.detail-empty-plate { display: grid; place-items: center; min-height: 320px; }

.job-cards { display: flex; flex-direction: column; gap: 6px; }
.job-row {
  position: relative;
  border-radius: 18px;
  min-width: 0;
  transition: background 0.16s var(--ease-ui), box-shadow 0.2s var(--ease-ui), transform 0.16s var(--ease-ui);
}
.job-row:not(.selected):hover {
  background: rgba(255, 255, 255, 0.48);
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.65);
}
.job-row.selected {
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(247, 250, 252, 0.86));
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.08),
    0 12px 26px -16px rgba(30, 52, 72, 0.36);
}
.job-row-main {
  display: grid;
  grid-template-columns: 40px minmax(0, 1fr);
  gap: 13px;
  align-items: start;
  width: 100%;
  padding: 15px 15px 6px;
  text-align: left;
  border: 0;
  background: transparent;
  color: inherit;
  min-width: 0;
}
.job-card-body { min-width: 0; display: flex; flex-direction: column; gap: 4px; }
.job-card-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.job-card-title {
  font-size: 15px;
  font-weight: 600;
  line-height: 1.45;
  color: var(--ink);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.job-card-salary {
  flex-shrink: 0;
  font-size: 14px;
  font-weight: 650;
  color: var(--ink);
  white-space: nowrap;
}
.job-card-company {
  font-size: 13.5px;
  line-height: 1.45;
  color: var(--ink-2);
  overflow-wrap: anywhere;
}
.job-card-meta {
  font-size: 12.5px;
  line-height: 1.5;
  color: var(--ink-3);
  overflow-wrap: anywhere;
}
.meta-sep { margin: 0 5px; opacity: 0.55; }
.job-card-foot {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px 8px;
  margin-top: 3px;
}
.job-tag {
  display: inline-flex;
  align-items: center;
  width: fit-content;
  padding: 2px 8px;
  border-radius: 99px;
  font-size: 11.5px;
  font-weight: 550;
  line-height: 1.45;
}
.source-tag { background: var(--accent-soft); color: var(--accent-ink); }
.job-source-note { font-size: 11.5px; color: var(--ink-3); }
.source-difference {
  padding: 1px 7px;
  border-radius: 99px;
  background: var(--warning-soft);
  color: var(--warning);
  font-size: 11.5px;
  font-weight: 550;
}
.job-time { font-size: 11px; color: var(--ink-3); }
.job-row-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  padding: 0 14px 12px 68px;
}
.job-row-actions .btn-sm { min-height: 30px; padding: 0 10px; font-size: 12px; }
.cancel-fav-link { font-size: 12px; color: var(--ink-3); }
.cancel-fav-link:hover { color: var(--danger); }
.job-row :deep(.notice) { margin: 0 14px 12px; }

/* 分页栏 */
.results-footer {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 18px 8px 6px;
  text-align: center;
}
.pagination-summary { color: var(--ink-2); font-size: 12.5px; }
.pagination { display: flex; align-items: center; gap: 6px; }
.pagination-pages { display: flex; align-items: center; gap: 4px; }
.pagination-page, .pagination-arrow {
  display: inline-grid;
  place-items: center;
  min-width: 34px;
  height: 34px;
  padding: 0 9px;
  border: 0;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.55);
  color: var(--ink-2);
  font-size: 13px;
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.06);
  transition: background 0.15s, color 0.15s, box-shadow 0.15s;
}
.pagination-page:hover:not(:disabled), .pagination-arrow:hover:not(:disabled) {
  background: #fff;
  color: var(--ink);
  box-shadow: 0 0 0 1px rgba(30, 52, 72, 0.12), 0 4px 10px -6px rgba(30, 52, 72, 0.35);
}
.pagination-page.active {
  background: linear-gradient(180deg, #323d48, #131920 68%);
  color: #fff;
  font-weight: 600;
  box-shadow: 0 4px 10px -4px rgba(15, 25, 35, 0.45);
}
.pagination-arrow { color: var(--ink); font-size: 20px; line-height: 1; }
.pagination-arrow:disabled { color: var(--ink-3); opacity: 0.45; cursor: not-allowed; }
.pagination-ellipsis { min-width: 18px; color: var(--ink-3); text-align: center; }

/* 右侧详情玻璃阅读卡 */
.job-detail {
  min-width: 0;
  padding: 28px 32px 36px;
  overflow-wrap: anywhere;
}
.dual .job-detail {
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}
.detail-head {
  display: flex;
  align-items: flex-start;
  gap: 16px;
  margin-bottom: 18px;
}
.detail-mark {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  font-size: 19px;
}
.detail-head-main { min-width: 0; flex: 1; }
.job-detail h2 {
  font-size: clamp(22px, 2.2vw, 28px);
  line-height: 1.3;
  font-weight: 650;
  letter-spacing: -0.015em;
  color: var(--ink);
  margin: 0;
}
.detail-company {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px;
  margin-top: 8px;
  font-size: 14px;
  color: var(--ink-2);
}
.detail-salary {
  margin-left: 10px;
  font-size: 16px;
  font-weight: 650;
  color: var(--ink);
}
.detail-sticky {
  position: sticky;
  top: 0;
  z-index: 3;
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  gap: 10px 16px;
  padding: 12px 14px;
  margin: 0 -14px 18px;
  border-radius: 16px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.94), rgba(248, 251, 253, 0.86));
  backdrop-filter: blur(18px);
  box-shadow: inset 0 1px 0 #fff, 0 0 0 1px rgba(30, 52, 72, 0.06), 0 8px 20px -16px rgba(30, 52, 72, 0.25);
}
.detail-sources, .detail-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  align-items: center;
}
.source-pill {
  min-height: 34px;
  padding: 5px 13px;
  border: 1px solid rgba(30, 52, 72, 0.1);
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.05);
  color: var(--ink-2);
  font-size: 13px;
  font-weight: 500;
  text-align: left;
  transition: background 0.15s, color 0.15s, border-color 0.15s, box-shadow 0.15s;
}
.source-pill:hover { color: var(--ink); background: rgba(255, 255, 255, 0.8); }
.source-pill[aria-pressed="true"] {
  background: #fff;
  color: var(--ink);
  border-color: rgba(20, 26, 33, 0.16);
  font-weight: 600;
  box-shadow: 0 2px 6px -2px rgba(30, 52, 72, 0.18);
}
.detail-actions .btn { min-height: 38px; padding-inline: 16px; }

.source-diff-banner {
  padding: 9px 13px;
  margin-bottom: 14px;
  border-radius: 12px;
  background: var(--warning-soft);
  color: var(--warning);
  font-size: 13px;
}
.source-comparison {
  padding: 10px 14px;
  margin-bottom: 16px;
  border-radius: 14px;
  background: rgba(219, 158, 34, 0.1);
  border: 1px solid rgba(219, 158, 34, 0.24);
  font-size: 13.5px;
}
.source-comparison summary { cursor: pointer; font-weight: 550; color: var(--warning); }
.source-comparison p { margin-top: 6px; color: var(--ink-2); }

.detail-facts {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(136px, 1fr));
  gap: 10px;
  margin: 0 0 18px;
}
.detail-facts > div {
  padding: 11px 14px;
  border-radius: 14px;
  background: rgba(38, 60, 80, 0.045);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.65);
}
.detail-facts dt { font-size: 11.5px; color: var(--ink-3); margin-bottom: 3px; }
.detail-facts dd { margin: 0; font-size: 14px; font-weight: 550; color: var(--ink); }

.detail-times {
  display: flex;
  flex-wrap: wrap;
  gap: 6px 18px;
  align-items: center;
  padding: 12px 0 18px;
  margin-bottom: 20px;
  border-bottom: 1px solid var(--line);
  font-size: 12px;
  color: var(--ink-3);
}
.detail-times p { margin: 0; }
.origin-link { margin-left: auto; font-size: 12.5px; }
.detail-body { min-width: 0; }
.job-description {
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  word-break: normal;
  font-family: inherit;
  font-size: 14.5px;
  line-height: 1.85;
  max-width: 72ch;
  color: var(--ink-2);
}
.detail-missing { font-size: 14px; line-height: 1.75; color: var(--ink-3); margin-bottom: 14px; }
.detail-retry-btn { margin-top: 8px; }

/* 弹窗与抽屉 */
.modal-lead { font-size: 14px; color: var(--ink-2); line-height: 1.7; }
.jd-origin {
  padding: 10px 14px;
  margin-bottom: 18px;
  border-radius: 12px;
  background: rgba(38, 60, 80, 0.05);
  font-size: 12.5px;
  color: var(--ink-2);
  overflow-wrap: anywhere;
}
.job-jd-form textarea { line-height: 1.8; }
.jd-drawer-actions { margin-top: 0; }

/* 窄屏与单列详情 */
.back-list { margin-bottom: 16px; }
.single-detail { padding-top: 14px; }
.single-detail .job-workspace { margin-top: 0; }
.single-detail .job-detail { padding: 20px 18px 104px; }
.single-detail .detail-sticky { position: static; margin: 0 0 16px; }
.single-detail .detail-actions {
  position: fixed;
  inset: auto 0 0;
  z-index: 10;
  justify-content: flex-end;
  padding: 12px 16px max(12px, env(safe-area-inset-bottom));
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(20px);
  border-top: 1px solid var(--line);
  box-shadow: 0 -10px 28px -18px rgba(20, 40, 60, 0.28);
}
.single-detail .detail-actions .btn { min-height: 44px; }

@media (max-width: 1180px) {
  .job-search-fields { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .job-filters { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .job-workspace.dual { grid-template-columns: minmax(320px, 370px) minmax(0, 1fr); gap: 18px; }
}
@media (max-width: 768px) {
  .job-search-page .btn,
  .job-search-page input:not([type="checkbox"]),
  .job-search-page select,
  .source-pill { min-height: 44px; }
  .filter-field > select, .salary-filter details > summary { height: 44px; min-height: 44px; }
  .origin-link { margin-left: 0; }
}
@media (max-width: 600px) {
  .jobs-head { align-items: flex-start; gap: 14px; }
  .jobs-head h1 { font-size: 26px; }
  .search-plate { padding: 16px; }
  .job-search-fields { grid-template-columns: minmax(0, 1fr); }
  .job-search-fields input, .job-jd-form input, .job-jd-form textarea { font-size: 16px; }
  .source-checks legend { float: none; width: 100%; line-height: 1.5; margin-bottom: 4px; }
  .runbar-stop { margin-left: 0; }
  .mobile-filter-toggle { display: inline-flex; }
  .job-filters { display: none; grid-template-columns: 1fr; }
  .job-filters.expanded { display: grid; }
  .filter-heading > span { flex-basis: 100%; }
  .job-card-top { flex-direction: column; gap: 4px; }
  .job-row-actions { padding-left: 14px; }
  .detail-head { gap: 12px; }
  .detail-mark { width: 42px; height: 42px; font-size: 17px; }
  .detail-salary { margin-left: 0; width: 100%; }
  .detail-facts { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .pagination { width: 100%; justify-content: space-between; }
  .pagination-pages { overflow-x: auto; max-width: calc(100vw - 120px); padding-bottom: 2px; }
}
@media (prefers-reduced-motion: reduce) {
  .job-search-page * { scroll-behavior: auto !important; transition: none !important; animation: none !important; }
}
</style>
