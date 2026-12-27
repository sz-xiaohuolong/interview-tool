<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { RouterLink, useRoute } from 'vue-router'
import {
  BriefcaseBusiness,
  ChevronDown,
  ChevronRight,
  ExternalLink,
  FileText,
  FolderOpen,
  GitBranch,
  LockKeyhole,
  Paperclip,
  Pencil,
  Plus,
  Search,
  Trash2,
  Upload,
} from 'lucide-vue-next'
import { DropdownMenuRoot, DropdownMenuTrigger, DropdownMenuPortal, DropdownMenuContent, DropdownMenuItem } from 'reka-ui'
import { errorMessage, post, put, request } from '../../api'
import { dateTime } from '../../format'
import type { Document, Material, MaterialKind } from '../../types'
import Modal from '../../components/common/Modal.vue'
import Notice from '../../components/common/Notice.vue'
import EmptyState from '../../components/common/EmptyState.vue'
import SourceCodeEvidence from '../../components/interview/SourceCodeEvidence.vue'
import LoadingState from '../../components/common/LoadingState.vue'
import FileDropzone from '../../components/material/FileDropzone.vue'
import PrismFacetTag from '../../components/prism/PrismFacetTag.vue'
import { sourceLabel } from '../../api/job-search'

const kinds: { value: MaterialKind; label: string; description: string; facet: number }[] = [
  { value: 'RESUME', label: '简历', description: '保存真实经历，让每一道押题都有依据。', facet: 3 },
  { value: 'PROJECT', label: '项目', description: '补充项目背景、技术选择和个人职责，准备更深入的追问。', facet: 2 },
  { value: 'JD', label: '目标 JD', description: '保存目标岗位要求，配置面试时可直接选用。', facet: 4 },
]
const materials = ref<Material[]>([])
const route = useRoute()
const requestedKind = String(route.query.kind || '')
type FilterKind = MaterialKind | 'ALL'
const kind = ref<FilterKind>(['RESUME', 'PROJECT', 'JD'].includes(requestedKind) ? requestedKind as MaterialKind : 'ALL')
const search = ref('')
const filters = [{ value: 'ALL' as const, label: '全部' }, ...kinds]
const currentKind = computed(() => kinds.find(item => item.value === kind.value))
const visibleMaterials = computed(() => {
  const query = search.value.trim().toLocaleLowerCase()
  return materials.value
    .filter(item => (kind.value === 'ALL' || item.kind === kind.value) && (!query || `${item.name}\n${item.content}`.toLocaleLowerCase().includes(query)))
    .sort((a, b) => Date.parse(b.updatedAt) - Date.parse(a.updatedAt) || a.id.localeCompare(b.id))
})
function filterCount(value: FilterKind) {
  return value === 'ALL' ? materials.value.length : materials.value.filter(material => material.kind === value).length
}
function kindMeta(value: MaterialKind) {
  return kinds.find(item => item.value === value) || kinds[0]!
}
function fileExt(filename: string) {
  return filename.split('.').pop()?.toUpperCase() || 'FILE'
}
const menuOpen = ref(false)
let overviewFocus: HTMLElement | null = null
let returnToDetail = false
function rememberOverview() {
  overviewFocus = document.activeElement instanceof HTMLElement ? document.activeElement : null
}
async function restoreOverview(event: Event) {
  event.preventDefault()
  await nextTick()
  if (detailOpen.value || editorOpen.value) return
  const target = overviewFocus?.isConnected ? overviewFocus : document.querySelector<HTMLElement>('.material-add')
  target?.focus({ preventScroll: true })
  // Reka 的滚动锁负责恢复窗口位置；焦点恢复不触发额外滚动。
}
function excerpt(material: Material) {
  const text = material.content.trim() || material.documents.find(item => item.text.trim())?.text || ''
  return { text: text.replace(/\s+/g, ' ').trim().slice(0, 240), source: material.content.trim() ? '正文摘录' : '附件摘录' }
}
const repositoryLabels: Record<string, string> = {
  PENDING: '等待读取',
  READING: '正在读取',
  READY: '读取成功',
  PARTIAL: '部分可用',
  FAILED: '读取失败',
  SKIPPED: '仅使用项目资料',
}
function repositoryBadgeClass(status: string) {
  if (status === 'READY') return ''
  if (status === 'PARTIAL') return 'badge-orange'
  if (status === 'FAILED') return 'badge-red'
  return 'badge-gray'
}
function fileSize(size: number) {
  return size < 1024 ? `${size} B` : size < 1024 * 1024 ? `${(size / 1024).toFixed(1)} KiB` : `${(size / 1024 / 1024).toFixed(1)} MiB`
}
const loading = ref(true)
const loadError = ref('')
const pageError = ref('')
const busy = ref(false)
const editorOpen = ref(false)
const detailOpen = ref(false)
const editorKind = ref<MaterialKind>('RESUME')
const editingId = ref<string | null>(null)
const name = ref('')
const content = ref('')
const githubUrl = ref('')
const resumeMode = ref<'upload' | 'text'>('upload')
const resumeFile = ref<File | null>(null)
const resumeSelectionError = ref('')
const formError = ref('')
const detailError = ref('')
const detailMessage = ref('')
const selectedId = ref<string | null>(null)
const selected = computed(() => materials.value.find(item => item.id === selectedId.value))
const pendingDocuments = ref<File[]>([])
const uploadForm = computed(() => editorKind.value === 'RESUME' && !editingId.value && resumeMode.value === 'upload')
const editorLabel = computed(() => kindMeta(editorKind.value).label)

async function loadMaterials() {
  loading.value = true
  loadError.value = ''
  try {
    materials.value = await request<Material[]>('/materials')
    openRequestedMaterial()
  } catch (error) {
    loadError.value = errorMessage(error)
  } finally {
    loading.value = false
  }
}

function replaceMaterial(material: Material) {
  const index = materials.value.findIndex(item => item.id === material.id)
  if (index === -1) materials.value.unshift(material)
  else materials.value[index] = material
}

function showDetails(material: Material, remember = true) {
  if (remember) rememberOverview()
  selectedId.value = material.id
  pendingDocuments.value = []
  detailError.value = ''
  detailMessage.value = ''
  detailOpen.value = true
}

function openRequestedMaterial() {
  const materialId = typeof route.query.materialId === 'string' ? route.query.materialId : ''
  if (!materialId) return
  const requested = materials.value.find(item => item.id === materialId && (!route.query.kind || item.kind === route.query.kind))
  if (!requested) {
    detailOpen.value = false
    pageError.value = '目标资料不存在或已删除，可从当前列表选择其他资料。'
    return
  }
  pageError.value = ''
  search.value = ''
  kind.value = requested.kind
  showDetails(requested)
}
watch(() => [route.query.materialId, route.query.kind], () => {
  if (!loading.value && !loadError.value) openRequestedMaterial()
})

async function openEditor(material?: Material, newKind?: MaterialKind) {
  if (busy.value || loading.value) return
  returnToDetail = detailOpen.value
  if (!returnToDetail) rememberOverview()
  menuOpen.value = false
  editingId.value = material?.id || null
  editorKind.value = material?.kind || newKind || (kind.value === 'ALL' ? 'RESUME' : kind.value)
  name.value = material?.name || ''
  content.value = material?.content || ''
  githubUrl.value = material?.repository?.url || ''
  resumeFile.value = null
  resumeSelectionError.value = ''
  resumeMode.value = 'upload'
  formError.value = ''
  detailOpen.value = false
  await nextTick()
  editorOpen.value = true
}

function fileError(files: File[], materialKind: MaterialKind) {
  const extensions = materialKind === 'RESUME' ? ['pdf', 'docx', 'md', 'markdown'] : ['pdf', 'docx', 'md', 'markdown', 'txt']
  for (const file of files) {
    if (!extensions.includes(file.name.split('.').pop()?.toLowerCase() || '')) {
      return `“${file.name}”格式不支持；${materialKind === 'RESUME' ? '简历支持 PDF、DOCX、Markdown。' : '项目支持 PDF、DOCX、Markdown、TXT。'}`
    }
    if (!file.size) return `“${file.name}”为空文件，请重新选择。`
    if (file.size > 5 * 1024 * 1024) return `“${file.name}”超过单文件 5 MiB 的限制。`
  }
  return ''
}

function chooseResume(files: File[]) {
  if (busy.value || !files.length) return
  resumeSelectionError.value = files.length !== 1 ? '每次请选择一份简历文件。' : fileError(files, 'RESUME')
  formError.value = resumeSelectionError.value
  resumeFile.value = formError.value ? null : files[0]!
}

async function closeEditor(value: boolean) {
  if (busy.value) return
  editorOpen.value = value
  if (!value && returnToDetail && selected.value) {
    await nextTick()
    detailOpen.value = true
  }
}

async function saveMaterial() {
  if (busy.value) return
  formError.value = ''
  if (uploadForm.value) {
    if (resumeSelectionError.value) { formError.value = resumeSelectionError.value; return }
    if (!resumeFile.value) { formError.value = '请先选择一份简历文件。'; return }
    formError.value = fileError([resumeFile.value], 'RESUME')
  } else if (!name.value.trim()) {
    formError.value = '请填写资料名称。'
  } else if (editorKind.value !== 'PROJECT' && !editingId.value && !content.value.trim()) {
    formError.value = '请填写资料正文。'
  }
  if (formError.value) return
  busy.value = true
  try {
    let material: Material
    if (uploadForm.value) {
      const body = new FormData()
      body.append('kind', 'RESUME')
      if (name.value.trim()) body.append('name', name.value.trim())
      body.append('file', resumeFile.value!)
      material = await request<Material>('/materials/upload', { method: 'POST', body })
    } else {
      const previousUrl = materials.value.find(item => item.id === editingId.value)?.repository?.url || ''
      const body = {
        name: name.value.trim(),
        content: content.value,
        ...(editorKind.value === 'PROJECT' && (githubUrl.value.trim() || previousUrl) ? { githubUrl: githubUrl.value.trim() } : {}),
      }
      material = editingId.value
        ? await put<Material>(`/materials/${editingId.value}`, body)
        : await post<Material>('/materials', { kind: editorKind.value, ...body })
    }
    replaceMaterial(material)
    if (!visibleMaterials.value.some(item => item.id === material.id)) {
      kind.value = material.kind
      search.value = ''
    }
    editorOpen.value = false
    await nextTick()
    showDetails(material, false)
    detailMessage.value = '资料已保存到本机。'
  } catch (error) {
    formError.value = errorMessage(error)
  } finally {
    busy.value = false
  }
}

function chooseDocuments(files: File[]) {
  if (busy.value || !selected.value || !files.length) return
  detailError.value = fileError(files, selected.value.kind)
  if (detailError.value) return
  if (selected.value.documents.length + files.length > 20) {
    detailError.value = '每份资料最多保存 20 个附件，请减少文件数量。'
    return
  }
  pendingDocuments.value = files
  detailMessage.value = ''
}

async function uploadDocuments() {
  if (busy.value || !selected.value || !pendingDocuments.value.length) return
  busy.value = true
  detailError.value = ''
  detailMessage.value = ''
  let saved = 0
  try {
    while (pendingDocuments.value.length) {
      const body = new FormData()
      body.append('file', pendingDocuments.value[0]!)
      const material = await request<Material>(`/materials/${selected.value.id}/documents`, { method: 'POST', body })
      replaceMaterial(material)
      pendingDocuments.value.shift()
      saved++
    }
    detailMessage.value = `已保存 ${saved} 个附件。`
  } catch (error) {
    detailError.value = `${saved ? `已保存 ${saved} 个附件，` : ''}${errorMessage(error)} 未保存的文件仍在待上传列表中。`
  } finally {
    busy.value = false
  }
}

async function deleteMaterial(material: Material) {
  if (busy.value || !window.confirm(`删除“${material.name}”及其所有附件？此操作无法撤销，已有面试记录会保留。`)) return
  busy.value = true
  pageError.value = ''
  detailError.value = ''
  try {
    await request(`/materials/${material.id}`, { method: 'DELETE' })
    materials.value = materials.value.filter(item => item.id !== material.id)
    if (selectedId.value === material.id) detailOpen.value = false
  } catch (error) {
    if (detailOpen.value) detailError.value = errorMessage(error)
    else pageError.value = errorMessage(error)
  } finally {
    busy.value = false
  }
}

async function deleteDocument(document: Document) {
  if (busy.value || !selected.value || !window.confirm(`删除附件“${document.name}”？此操作无法撤销。`)) return
  busy.value = true
  detailError.value = ''
  detailMessage.value = ''
  try {
    await request(`/materials/${selected.value.id}/documents/${document.id}`, { method: 'DELETE' })
    selected.value.documents = selected.value.documents.filter(item => item.id !== document.id)
    detailMessage.value = '附件已删除。'
  } catch (error) {
    detailError.value = errorMessage(error)
  } finally {
    busy.value = false
  }
}

function interviewRoute(material: Material) {
  return { path: `/configure/${material.kind === 'RESUME' ? 'resume' : 'project'}`, query: { materialId: material.id } }
}

onMounted(loadMaterials)
</script>

<template>
  <main class="page materials-page">
    <header class="page-heading heading-row materials-header">
      <div>
        <h1>我的资料库</h1>
        <p>整理你的经历、项目与目标岗位，为每次练习提供真实背景。</p>
      </div>
      <DropdownMenuRoot v-model:open="menuOpen">
        <DropdownMenuTrigger class="btn btn-ink material-add" :disabled="busy || loading || !!loadError">
          <Plus :size="17" aria-hidden="true" />
          <span>新增资料</span>
          <ChevronDown :size="15" aria-hidden="true" />
        </DropdownMenuTrigger>
        <DropdownMenuPortal>
          <DropdownMenuContent
            class="material-create-menu"
            align="end"
            :side-offset="8"
            @close-auto-focus="event => { if (editorOpen) event.preventDefault() }"
          >
            <DropdownMenuItem v-for="item in kinds" :key="item.value" as-child @select="openEditor(undefined, item.value)">
              <button type="button">
                <span class="menu-facet-dot" :style="{ background: `var(--f${item.facet})` }" aria-hidden="true" />
                <span>新增{{ item.label }}</span>
              </button>
            </DropdownMenuItem>
          </DropdownMenuContent>
        </DropdownMenuPortal>
      </DropdownMenuRoot>
    </header>

    <div class="materials-toolbar">
      <div class="material-filters seg" role="group" aria-label="资料分类">
        <button
          v-for="item in filters"
          :key="item.value"
          type="button"
          class="material-filter"
          :class="{ active: kind === item.value }"
          :data-kind="item.value"
          :aria-pressed="kind === item.value"
          @click="kind = item.value"
        >
          <span>{{ item.label }}</span>
          <span v-if="!loading && !loadError" class="material-count mono">{{ filterCount(item.value) }}</span>
        </button>
      </div>
      <div class="material-search">
        <Search :size="16" aria-hidden="true" />
        <label for="materials-search" class="sr-only">搜索资料名称或手工正文</label>
        <input
          id="materials-search"
          v-model="search"
          type="search"
          placeholder="搜索名称或正文"
          :disabled="loading || !!loadError"
        />
      </div>
    </div>

    <p v-if="search.trim() && !loading && !loadError" class="material-results mono" role="status">
      匹配 {{ visibleMaterials.length }} 份资料
    </p>
    <Notice v-if="pageError" :message="pageError" kind="error" />
    <LoadingState v-if="loading" label="正在读取本机资料…" />
    <div v-else-if="loadError" class="plate material-load-error">
      <Notice :message="loadError" kind="error" />
      <button type="button" class="btn btn-glass" @click="loadMaterials">重新加载</button>
    </div>
    <template v-else>
      <div v-if="!visibleMaterials.length" class="plate material-empty">
        <EmptyState
          :title="search.trim() ? '没有匹配的资料' : currentKind ? `还没有${currentKind.label}` : '还没有资料'"
          :description="search.trim() ? '试试其他名称或手工正文关键词，附件内容不参与搜索。' : kind === 'ALL' || kind === 'RESUME' ? '上传简历或填写正文，开始整理你的面试资料。' : kind === 'PROJECT' ? '保存项目背景和个人职责后，可继续添加附件。' : '保存目标岗位的完整要求，配置面试时可直接选用。'"
        />
        <div class="material-empty-actions">
          <button v-if="search.trim()" type="button" class="btn btn-glass" @click="search = ''">清空搜索</button>
          <button v-else type="button" class="btn btn-ink" @click="openEditor()">
            <Plus :size="16" aria-hidden="true" />
            <span>{{ kind === 'ALL' || kind === 'RESUME' ? '新增简历' : `新增${currentKind?.label}` }}</span>
          </button>
        </div>
      </div>

      <div v-else class="material-grid" aria-label="资料列表">
        <article v-for="material in visibleMaterials" :key="material.id" class="plate material-card">
          <div class="material-meta">
            <PrismFacetTag :index="kindMeta(material.kind).facet" class="material-type">
              <FileText v-if="material.kind === 'RESUME'" :size="14" aria-hidden="true" />
              <FolderOpen v-else-if="material.kind === 'PROJECT'" :size="14" aria-hidden="true" />
              <BriefcaseBusiness v-else :size="14" aria-hidden="true" />
              <span>{{ kindMeta(material.kind).label }}</span>
            </PrismFacetTag>
            <time class="mono" :datetime="material.updatedAt">{{ dateTime(material.updatedAt) }}</time>
          </div>

          <h2>
            <button
              type="button"
              class="material-select"
              :data-material-preview="material.id"
              :title="material.name"
              @click="showDetails(material)"
            >{{ material.name }}</button>
          </h2>

          <div class="material-excerpt">
            <span v-if="excerpt(material).text" class="material-excerpt-label">{{ excerpt(material).source }}</span>
            <p :class="{ 'excerpt-empty': !excerpt(material).text }">{{ excerpt(material).text || '暂无正文，可打开资料补充。' }}</p>
          </div>

          <div class="material-assets">
            <span class="asset-pill mono">
              <Paperclip :size="13" aria-hidden="true" />
              <span>{{ material.documents.length }} 个附件</span>
            </span>
            <div v-if="material.kind === 'PROJECT'" class="material-repo-status">
              <template v-if="material.repository">
                <span class="repo-name mono" :title="material.repository.repository">
                  <GitBranch :size="13" aria-hidden="true" />
                  <span>{{ material.repository.repository }}</span>
                </span>
                <span class="badge" :class="repositoryBadgeClass(material.repository.status)">
                  {{ repositoryLabels[material.repository.status] || '状态待确认' }}
                </span>
              </template>
              <span v-else class="repo-empty">未关联仓库</span>
            </div>
          </div>

          <div class="card-actions">
            <button type="button" class="btn btn-glass btn-sm card-view-btn" :disabled="busy" @click="showDetails(material)">查看</button>
            <button type="button" class="btn btn-ghost btn-sm" :disabled="busy" @click="openEditor(material)">
              <Pencil :size="14" aria-hidden="true" />
              <span>编辑</span>
            </button>
            <button type="button" class="btn btn-ghost btn-sm card-delete-btn" :disabled="busy" @click="deleteMaterial(material)">
              <Trash2 :size="14" aria-hidden="true" />
              <span>删除</span>
            </button>
          </div>
        </article>
      </div>
    </template>

    <p class="footer-note materials-privacy">
      <LockKeyhole :size="14" aria-hidden="true" />
      <span>资料与附件保存在本机。开始练习时，相关资料会发送给已配置的模型服务。</span>
    </p>

    <Modal
      :open="editorOpen"
      :title="`${editingId ? '编辑' : '新增'}${editorLabel}`"
      :description="editingId ? '仅修改名称与手工填写的正文；附件请在资料详情中单独管理。' : '保存你的真实资料，为面试和复盘提供依据。'"
      :busy="busy"
      @update:open="closeEditor"
      @close-auto-focus="restoreOverview"
    >
      <form class="material-editor" @submit.prevent="saveMaterial">
        <Notice :message="formError" kind="error" />
        <div v-if="editorKind === 'RESUME' && !editingId" class="segmented form-field" role="group" aria-label="简历录入方式">
          <button type="button" class="segment" :class="{ active: resumeMode === 'upload' }" :disabled="busy" @click="resumeMode = 'upload'; formError = ''">上传简历</button>
          <button type="button" class="segment" :class="{ active: resumeMode === 'text' }" :disabled="busy" @click="resumeMode = 'text'; formError = ''">手动填写</button>
        </div>

        <div class="form-field">
          <label for="material-name">{{ editorKind === 'PROJECT' ? '项目名称' : '资料名称' }}{{ uploadForm ? '（选填）' : '' }}</label>
          <input
            id="material-name"
            v-model="name"
            :disabled="busy"
            :required="!uploadForm"
            maxlength="120"
            :placeholder="uploadForm ? '留空时使用文件名' : editorKind === 'PROJECT' ? '例如：企业知识库问答系统' : editorKind === 'JD' ? '例如：Java 后端开发岗位' : '例如：后端开发简历'"
          />
        </div>

        <div v-if="uploadForm" class="form-field">
          <FileDropzone id="resume-file" label="选择简历文件" accept=".pdf,.docx,.md,.markdown" :disabled="busy" @files="chooseResume">
            支持 PDF、DOCX、Markdown；单文件不超过 5 MiB。
          </FileDropzone>
          <p class="form-help">扫描 PDF 请先转换为可选择文字的文档。</p>
          <div v-if="resumeFile" class="pending-files">
            <div class="pending-file-row">
              <span class="file-ext-pill mono">{{ fileExt(resumeFile.name) }}</span>
              <div class="pending-file-meta">
                <strong>{{ resumeFile.name }}</strong>
                <span class="mono muted">{{ fileSize(resumeFile.size) }} · 待上传</span>
              </div>
              <button type="button" class="btn btn-ghost btn-sm" :disabled="busy" @click="resumeFile = null">取消选择</button>
            </div>
          </div>
        </div>

        <div v-else class="form-field">
          <label for="material-content">{{ editorKind === 'PROJECT' ? '项目简介、技术栈与个人职责' : editorKind === 'JD' ? '岗位要求' : '手工正文' }}</label>
          <textarea
            id="material-content"
            v-model="content"
            :disabled="busy"
            maxlength="24000"
            rows="8"
            :placeholder="editorKind === 'PROJECT' ? '项目简介：解决什么问题？\n技术栈：使用了哪些技术？\n个人职责：你具体负责哪些部分？\n实现细节：遇到的难点与取舍。' : '在此粘贴完整资料，可使用多行文本。'"
          />
          <p class="form-help">
            <span class="mono">{{ content.length.toLocaleString() }} / 24,000</span> 字符{{ editorKind === 'PROJECT' && !editingId ? '。保存后可继续添加多个项目文档。' : '。附件内容会独立保留。' }}
          </p>
        </div>

        <div v-if="editorKind === 'PROJECT'" class="form-field">
          <label for="material-github">GitHub 公开仓库（可选）</label>
          <input
            id="material-github"
            v-model="githubUrl"
            inputmode="url"
            placeholder="https://github.com/所有者/仓库"
            maxlength="300"
            :disabled="busy"
          />
          <p class="form-help">源码补充项目资料，仍需填写真实项目说明。每场准备时锁定代码版本，源码仅在复盘展示。</p>
          <p v-if="busy && githubUrl.trim()" role="status" class="form-help">正在核实公开仓库与代码版本…</p>
        </div>

        <div class="dialog-actions">
          <button type="button" class="btn btn-glass" :disabled="busy" @click="closeEditor(false)">取消</button>
          <button type="submit" class="btn btn-ink" :disabled="busy">
            <span v-if="busy" class="spinner" aria-hidden="true" />
            <span>{{ busy ? '正在保存…' : uploadForm ? '上传并保存' : '保存资料' }}</span>
          </button>
        </div>
      </form>
    </Modal>

    <Modal
      variant="drawer"
      :busy="busy"
      :open="detailOpen && !!selected"
      :title="selected?.name || '资料详情'"
      description="查看已保存的完整正文与附件解析文本，继续补充或整理资料。"
      @update:open="value => { if (!busy) detailOpen = value }"
      @close-auto-focus="restoreOverview"
    >
      <section v-if="selected" class="material-detail" aria-label="资料内容预览">
        <div class="material-detail-meta">
          <PrismFacetTag :index="kindMeta(selected.kind).facet">
            <span>{{ kindMeta(selected.kind).label }}</span>
          </PrismFacetTag>
          <span class="meta-dot" aria-hidden="true">·</span>
          <span class="mono">更新于 {{ dateTime(selected.updatedAt) }}</span>
        </div>

        <Notice :message="detailError" kind="error" />
        <Notice :message="detailMessage" />

        <section v-if="selected.jobSource" class="material-job-source" aria-label="岗位来源信息">
          <p class="source-meta-line">原站来源：{{ sourceLabel(selected.jobSource.source) }} · 原获取时间 <span class="mono">{{ dateTime(selected.jobSource.fetchedAt) }}</span></p>
          <p>{{ selected.jobSource.contentEdited ? '正文已由用户修改，保留原来源信息。' : '正文与获取时的原始内容一致。' }}</p>
          <a
            v-if="selected.jobSource.url"
            data-job-source-link
            class="text-link"
            :href="selected.jobSource.url"
            target="_blank"
            rel="noopener noreferrer"
          >
            <span>查看原岗位（新标签打开）</span>
            <ExternalLink :size="14" aria-hidden="true" />
          </a>
        </section>

        <SourceCodeEvidence v-if="selected.kind === 'PROJECT'" :source="selected.repository" />
        <p v-if="selected.kind === 'PROJECT' && !selected.repository" class="form-help repo-unlinked-hint">未关联 GitHub 仓库，可编辑资料补充。</p>

        <section class="material-reading paper">
          <div class="heading-row reading-header">
            <h3>手工正文</h3>
            <button type="button" class="text-link reading-edit" :disabled="busy" @click="openEditor(selected)">
              <Pencil :size="14" aria-hidden="true" />
              <span>编辑正文</span>
            </button>
          </div>
          <pre v-if="selected.content">{{ selected.content }}</pre>
          <p v-else class="reading-empty">
            尚未填写手工正文{{ selected.documents.length ? '，已上传的内容见下方附件。' : '，可通过编辑补充。' }}
          </p>
        </section>

        <section class="material-attachments">
          <div class="attachments-heading">
            <h3>附件</h3>
            <span class="attachments-count mono">{{ selected.documents.length }} / 20</span>
          </div>
          <p v-if="!selected.documents.length" class="muted tiny material-intro">暂无附件。</p>

          <div v-for="document in selected.documents" :key="document.id" class="document-item">
            <Notice
              v-if="document.truncated"
              message="此附件文本过长，服务端已截断至前 24,000 字符。下方展示全部已保存文本；如缺少关键内容，请拆分或精简后重新上传。"
              kind="warning"
            />
            <details class="document-details" :open="selected.documents.length === 1">
              <summary>
                <ChevronRight :size="15" class="document-chevron" aria-hidden="true" />
                <FileText :size="16" class="document-icon" aria-hidden="true" />
                <span class="document-name">{{ document.name }}</span>
                <small>查看全文</small>
              </summary>
              <div class="document-paper">
                <pre>{{ document.text }}</pre>
              </div>
            </details>
            <div class="document-footer">
              <button type="button" class="btn btn-ghost btn-sm document-delete" :disabled="busy" @click="deleteDocument(document)">
                <Trash2 :size="14" aria-hidden="true" />
                <span>删除附件</span>
              </button>
            </div>
          </div>

          <div v-if="selected.kind !== 'JD'" class="document-uploader">
            <FileDropzone
              id="document-files"
              label="添加附件（可多选）"
              :accept="selected.kind === 'RESUME' ? '.pdf,.docx,.md,.markdown' : '.pdf,.docx,.md,.markdown,.txt'"
              multiple
              :disabled="busy || selected.documents.length >= 20"
              @files="chooseDocuments"
            >
              {{ selected.kind === 'RESUME' ? '支持 PDF、DOCX、Markdown' : '支持 PDF、DOCX、Markdown、TXT' }}；单文件不超过 5 MiB。
            </FileDropzone>
            <p class="form-help">超长解析文本会截断并提示。</p>

            <div v-if="pendingDocuments.length" class="pending-files">
              <p class="pending-heading mono">待上传 {{ pendingDocuments.length }} 个文件</p>
              <ul class="pending-file-list">
                <li v-for="(file, index) in pendingDocuments" :key="`${file.name}-${index}`" class="pending-file-row">
                  <span class="file-ext-pill mono">{{ fileExt(file.name) }}</span>
                  <div class="pending-file-meta">
                    <strong>{{ file.name }}</strong>
                    <span class="mono muted">{{ fileSize(file.size) }}</span>
                  </div>
                </li>
              </ul>
              <div class="pending-actions">
                <button type="button" class="btn btn-ink btn-sm" :disabled="busy" @click="uploadDocuments">
                  <Upload v-if="!busy" :size="15" aria-hidden="true" />
                  <span v-else class="spinner" aria-hidden="true" />
                  <span>{{ busy ? '正在上传…' : '上传附件' }}</span>
                </button>
                <button type="button" class="btn btn-ghost btn-sm" :disabled="busy" @click="pendingDocuments = []">取消选择</button>
              </div>
            </div>
          </div>
        </section>
      </section>

      <template v-if="selected" #footer>
        <div class="material-detail-actions">
          <button type="button" class="btn btn-glass" :disabled="busy" @click="detailOpen = false">关闭</button>
          <RouterLink v-if="selected.kind !== 'JD' && !busy" class="btn btn-ink" :to="interviewRoute(selected)">
            {{ selected.kind === 'RESUME' ? '开始简历押题' : '开始项目面试' }}
          </RouterLink>
        </div>
      </template>
    </Modal>
  </main>
</template>

<style>
.material-create-menu {
  z-index: var(--layer-dialog);
  min-width: 192px;
  padding: 6px;
  border-radius: 16px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(246, 249, 252, 0.92));
  border: 1px solid rgba(30, 52, 72, 0.08);
  box-shadow:
    inset 0 1px 0 #fff,
    0 4px 8px -2px rgba(30, 52, 72, 0.08),
    0 22px 44px -16px rgba(20, 40, 60, 0.28);
  backdrop-filter: blur(22px) saturate(1.35);
}
.material-create-menu button {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  min-height: 38px;
  border: 0;
  border-radius: 11px;
  background: transparent;
  padding: 8px 12px;
  text-align: left;
  font-size: 13.5px;
  font-weight: 500;
  color: var(--ink-2);
  transition: background 0.14s ease, color 0.14s ease;
}
.menu-facet-dot {
  width: 8px;
  height: 8px;
  flex: none;
  display: inline-block;
  clip-path: polygon(50% 0, 100% 38%, 81% 100%, 19% 100%, 0 38%);
}
.material-create-menu [data-highlighted] {
  outline: none;
  background: rgba(38, 60, 80, 0.07);
  color: var(--ink);
}
@media (max-width: 768px) {
  .material-create-menu button { min-height: 44px; }
  .dialog-content:has(.material-editor) .icon-button { min-width: 44px; min-height: 44px; }
}
</style>

<style scoped>
.materials-page {
  --material-reading-size: 14.5px;
  --material-meta-size: 12.5px;
  --material-card-min: 290px;
}

/* 页头 */
.materials-header {
  align-items: flex-start;
  margin-bottom: 24px;
}
.materials-header h1 {
  font-size: clamp(28px, 3vw, 34px);
  line-height: 1.25;
  letter-spacing: -0.02em;
}
.material-add {
  min-height: 40px;
  flex-shrink: 0;
}

/* 工具栏：凹槽胶囊分段筛选 + 玻璃搜索 */
.materials-toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 14px 16px;
  justify-content: space-between;
  margin-bottom: 22px;
}
.material-filters {
  display: inline-flex;
  align-items: center;
  flex-wrap: nowrap;
  gap: 2px;
  max-width: 100%;
  overflow-x: auto;
  scrollbar-width: none;
  padding: 4px;
}
.material-filters::-webkit-scrollbar {
  display: none;
}
.material-filter {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  flex: 0 0 auto;
  min-height: 34px;
  padding: 6px 14px;
  border: 0;
  border-radius: 99px;
  background: transparent;
  color: var(--ink-2);
  font-size: 13.5px;
  font-weight: 500;
  white-space: nowrap;
  transition: background 0.16s var(--ease-ui), color 0.16s var(--ease-ui), box-shadow 0.16s var(--ease-ui);
}
.material-filter:hover {
  color: var(--ink);
}
.material-filter.active {
  color: var(--ink);
  font-weight: 600;
  background: linear-gradient(180deg, #ffffff, #f4f7f9);
  box-shadow:
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 2px 6px rgba(30, 52, 72, 0.14);
}
.material-count {
  font-size: 11.5px;
  color: var(--ink-3);
  font-variant-numeric: tabular-nums;
}
.material-filter.active .material-count {
  color: var(--ink-2);
}

.material-results {
  margin-bottom: 14px;
  color: var(--ink-3);
  font-size: var(--material-meta-size);
}

.material-search {
  flex: 0 1 300px;
  min-width: 220px;
  position: relative;
}
.material-search svg {
  position: absolute;
  left: 13px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--ink-3);
  pointer-events: none;
}
.material-search input {
  padding-left: 38px;
  min-height: 40px;
  border-radius: 99px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.86), rgba(248, 251, 253, 0.72));
  border-color: rgba(30, 52, 72, 0.1);
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.9),
    0 2px 8px -4px rgba(30, 52, 72, 0.14);
  backdrop-filter: blur(14px);
}
.material-search input:focus {
  background: #ffffff;
  border-color: var(--f3);
}

/* 等规格磨砂玻璃卡片网格（最多 3 列，末行不拉伸） */
.material-grid {
  display: grid;
  grid-template-columns: repeat(
    auto-fill,
    minmax(max(min(100%, var(--material-card-min)), calc((100% - 2 * var(--space-4)) / 3)), 1fr)
  );
  gap: var(--space-4);
}
.material-card {
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 272px;
  padding: 20px;
  border-radius: 20px;
  transition: transform 0.2s var(--ease-ui), box-shadow 0.22s var(--ease-ui);
}
.material-card:hover {
  transform: translateY(-2px);
  box-shadow:
    inset 0 1px 0 #fff,
    inset 0 0 0 1px rgba(255, 255, 255, 0.75),
    0 0 0 1px rgba(30, 52, 72, 0.12),
    0 6px 12px -4px rgba(30, 52, 72, 0.08),
    0 26px 46px -22px rgba(30, 52, 72, 0.28);
}
.material-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 14px;
  color: var(--ink-3);
  font-size: 12px;
}
.material-type {
  font-size: 12.5px;
  color: var(--ink-2);
  gap: 6px;
}
.material-meta time {
  white-space: nowrap;
  font-size: 12px;
  color: var(--ink-3);
}
.material-card h2 {
  margin-bottom: 12px;
}
.material-select {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
  overflow: hidden;
  width: 100%;
  border: 0;
  padding: 0;
  text-align: left;
  background: transparent;
  color: var(--ink);
  font-size: 16.5px;
  line-height: 1.48;
  font-weight: 600;
  letter-spacing: -0.01em;
  overflow-wrap: anywhere;
  transition: color 0.16s ease;
}
.material-select:hover {
  color: var(--accent-ink);
}

.material-excerpt {
  margin-bottom: 16px;
}
.material-excerpt-label {
  display: inline-block;
  margin-bottom: 5px;
  font-size: 11.5px;
  font-weight: 550;
  color: var(--ink-3);
  padding: 1px 7px;
  border-radius: 6px;
  background: rgba(38, 60, 80, 0.06);
}
.material-excerpt p {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
  overflow: hidden;
  font-size: 13.5px;
  line-height: 1.7;
  color: var(--ink-2);
}
.material-excerpt .excerpt-empty {
  color: var(--ink-3);
}

.material-assets {
  margin-top: auto;
  padding-bottom: 14px;
  display: flex;
  flex-direction: column;
  gap: 8px;
  align-items: flex-start;
  font-size: 12px;
  color: var(--ink-3);
}
.asset-pill {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 3px 9px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.06);
  color: var(--ink-2);
  font-size: 12px;
}
.material-repo-status {
  display: flex;
  flex-wrap: nowrap;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  width: 100%;
  min-width: 0;
}
.material-repo-status .badge {
  flex: none;
}
.repo-name {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  flex: 1 1 auto;
  min-width: 0;
  overflow: hidden;
  color: var(--ink-2);
  font-size: 12px;
}
.repo-name span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.repo-empty {
  font-size: 12px;
  color: var(--ink-3);
}

.card-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding-top: 12px;
  border-top: 1px solid var(--line);
}
.card-actions .btn {
  min-height: 34px;
  font-size: 12.5px;
}
.card-view-btn {
  padding-inline: 14px;
}
.card-delete-btn {
  margin-left: auto;
  color: var(--ink-3);
}
.card-delete-btn:hover:not(:disabled) {
  color: var(--danger);
  background: var(--danger-soft);
}

/* 空状态与错误态 */
.material-empty {
  padding: 40px 24px;
  text-align: center;
}
.material-empty :deep(.empty-state) {
  border: 0;
  padding: 12px 16px 8px;
}
.material-empty-actions {
  margin-top: 12px;
  display: flex;
  justify-content: center;
  gap: 10px;
}
.material-load-error {
  padding: 24px;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 8px;
}
.materials-privacy {
  margin-top: 28px;
  font-size: 12px;
  color: var(--ink-3);
}

/* 详情抽屉 */
.material-detail {
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 18px;
}
.material-detail-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--ink-3);
  font-size: 12.5px;
}
.meta-dot {
  color: var(--ink-3);
}
.material-detail-actions {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}
.material-detail-actions .btn {
  min-height: 38px;
}

.material-job-source {
  padding: 14px 16px;
  border-radius: 14px;
  background: rgba(70, 163, 228, 0.08);
  border: 1px solid rgba(70, 163, 228, 0.22);
  font-size: 13.5px;
  line-height: 1.7;
  overflow-wrap: anywhere;
}
.material-job-source p {
  margin-bottom: 6px;
  color: var(--ink-2);
}
.material-job-source .source-meta-line {
  color: var(--ink);
  font-weight: 500;
}
.repo-unlinked-hint {
  margin: 0;
}

/* 纸张质感正文阅读区（参考原型 .paper） */
.paper {
  position: relative;
  padding: 24px 28px 28px;
  background: linear-gradient(125deg, #ffffff 0%, #fdfefe 50%, #f3f6f8 100%);
  border-radius: 12px;
  box-shadow:
    inset 0 1px 0 #ffffff,
    0 0 0 1px rgba(30, 52, 72, 0.06),
    0 2px 4px rgba(30, 52, 72, 0.05),
    0 18px 34px -20px rgba(30, 52, 72, 0.24);
}
.reading-header {
  margin-bottom: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--line);
}
.reading-header h3 {
  font-size: 14.5px;
  color: var(--ink);
}
.reading-edit {
  border: 0;
  background: transparent;
  padding: 4px 8px;
  border-radius: 8px;
  min-height: 32px;
  flex-shrink: 0;
}
.reading-edit:hover:not(:disabled) {
  background: var(--accent-soft);
  text-decoration: none;
}
.material-reading pre {
  font-size: var(--material-reading-size);
  line-height: 1.85;
  max-width: 72ch;
  color: var(--ink);
  overflow-wrap: anywhere;
}
.reading-empty {
  font-size: 13.5px;
  color: var(--ink-3);
}

/* 附件区 */
.material-attachments {
  border-top: 1px solid var(--line);
  padding-top: 18px;
}
.attachments-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}
.attachments-heading h3 {
  font-size: 14.5px;
  color: var(--ink);
}
.attachments-count {
  font-size: 12px;
  color: var(--ink-3);
  padding: 2px 9px;
  border-radius: 99px;
  background: rgba(38, 60, 80, 0.06);
}

.document-item {
  margin-bottom: 12px;
  padding: 14px 16px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.72);
  border: 1px solid rgba(30, 52, 72, 0.08);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.85);
}
.document-details summary {
  list-style: none;
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 36px;
  font-size: 14px;
  font-weight: 550;
  color: var(--ink);
}
.document-details summary::-webkit-details-marker {
  display: none;
}
.document-chevron {
  color: var(--ink-3);
  transition: transform 0.16s var(--ease-ui);
}
.document-details[open] .document-chevron {
  transform: rotate(90deg);
}
.document-icon {
  color: var(--accent);
}
.document-name {
  overflow-wrap: anywhere;
  min-width: 0;
}
.document-details summary small {
  margin-left: auto;
  color: var(--ink-3);
  font-weight: 400;
  white-space: nowrap;
}
.document-paper {
  margin-top: 12px;
  padding: 18px 20px;
  border-radius: 10px;
  background: linear-gradient(125deg, #ffffff, #f7fafc);
  border: 1px solid rgba(30, 52, 72, 0.07);
}
.document-paper pre {
  font-size: 13.5px;
  line-height: 1.8;
  max-width: 72ch;
  color: var(--ink-2);
  overflow-wrap: anywhere;
}
.document-footer {
  display: flex;
  justify-content: flex-end;
  margin-top: 8px;
  padding-top: 8px;
  border-top: 1px solid rgba(30, 52, 72, 0.06);
}
.document-delete {
  color: var(--ink-3);
}
.document-delete:hover:not(:disabled) {
  color: var(--danger);
  background: var(--danger-soft);
}
.document-uploader {
  margin-top: 18px;
}

/* 待上传文件队列 */
.pending-files {
  margin-top: 12px;
  padding: 12px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.8);
  border: 1px solid rgba(30, 52, 72, 0.09);
  overflow-wrap: anywhere;
}
.pending-heading {
  font-size: 12px;
  font-weight: 550;
  color: var(--ink-2);
  margin-bottom: 8px;
}
.pending-file-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}
.pending-file-row {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.file-ext-pill {
  flex: none;
  padding: 3px 8px;
  border-radius: 7px;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.02em;
  color: var(--accent-ink);
  background: var(--accent-soft);
}
.pending-file-meta {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}
.pending-file-meta strong {
  font-size: 13px;
  font-weight: 550;
  color: var(--ink);
  overflow-wrap: anywhere;
}
.pending-file-meta span {
  font-size: 11.5px;
}
.pending-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
  padding-top: 10px;
  border-top: 1px solid var(--line);
}

@media (max-width: 768px) {
  .materials-page .btn,
  .material-editor .btn,
  .material-editor .segment,
  .material-detail .btn,
  .material-detail-actions .btn,
  .reading-edit,
  .document-details summary,
  .material-filter {
    min-height: 44px;
  }
  .materials-toolbar {
    gap: 12px;
  }
  .material-search {
    flex: 1 1 100%;
    min-width: 0;
  }
  .material-search input {
    min-height: 44px;
    font-size: 16px;
  }
  .material-card {
    padding: 16px;
    min-height: 240px;
  }
  .paper {
    padding: 18px 16px 20px;
  }
  .document-paper {
    padding: 14px;
  }
  .material-editor input:not([type="file"]),
  .material-editor textarea {
    font-size: 16px;
  }
}
@media (max-width: 560px) {
  .materials-header {
    flex-direction: column;
    gap: 14px;
  }
  .material-add {
    width: 100%;
  }
  .material-filter {
    padding-inline: 11px;
  }
}
@media (prefers-reduced-motion: reduce) {
  .material-card,
  .document-chevron,
  .material-filter,
  .material-select {
    transition: none;
  }
}
</style>
