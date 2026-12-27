<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { ArrowLeft, ArrowUpRight, Bot, Code2, User } from 'lucide-vue-next'
import { request, errorMessage } from '../../api'
import type { Message, Session } from '../../types'
import type { InterviewMessage, InterviewSession } from '../../models/interview'
import { displayDate, getSession, levelLabels, sessionTypeLabels } from '../../api/interviews'
import { modeNames } from '../../format'
import Notice from '../../components/common/Notice.vue'
import EmptyState from '../../components/common/EmptyState.vue'
import LoadingState from '../../components/common/LoadingState.vue'

type AnyMessage = Message | InterviewMessage

const props = withDefaults(defineProps<{ source?: 'legacy' | 'interview' }>(), { source: 'legacy' })
const route = useRoute()
const session = ref<Session | InterviewSession | null>(null)
const loading = ref(true)
const error = ref('')
const reload = ref(0)
const streamRef = ref<HTMLElement | null>(null)
const activeJumpId = ref('')

const answerCount = computed(() => session.value?.messages.filter(message => message.role === 'USER').length || 0)
const modeLabel = computed(() => session.value && 'mode' in session.value
  ? modeNames[session.value.mode]
  : sessionTypeLabels[session.value?.sessionType || 'COMPREHENSIVE'] || '综合面试')
const levelLabel = computed(() => session.value ? (levelLabels[session.value.level] || session.value.level) : '')
const reportHref = computed(() => {
  if (!session.value) return ''
  const id = encodeURIComponent(session.value.id)
  return props.source === 'interview'
    ? session.value.status === 'REPORT_READY' ? `/interviews/${id}` : ''
    : session.value.status === 'COMPLETED' ? `/reports/${id}` : ''
})

function formatValidTime(value?: string): string {
  if (!value) return ''
  const timestamp = new Date(value).getTime()
  if (!Number.isFinite(timestamp) || timestamp <= 0) return ''
  return displayDate(value)
}

function isFollowUp(message: AnyMessage): boolean {
  if ('followUp' in message) return Boolean(message.followUp)
  return message.questionKind === 'FOLLOW_UP'
}

function isReply(message: AnyMessage): boolean {
  return 'kind' in message && message.kind === 'REPLY'
}

function speakerLabel(message: AnyMessage): string {
  if (message.role === 'USER') return '我的回答'
  if (isReply(message)) return '面试官回应'
  return '面试官'
}

function truncateText(text: string, maxLen = 28): string {
  const clean = text.replace(/\s+/g, ' ').trim()
  return clean.length > maxLen ? `${clean.slice(0, maxLen)}…` : clean
}

const sessionCreatedLabel = computed(() => formatValidTime(session.value?.createdAt))

const messageMetaMap = computed(() => {
  const map = new Map<string, { numberLabel: string; followUp: boolean; reply: boolean; hasCode: boolean; timeLabel: string }>()
  let mainSeq = 0
  for (const message of session.value?.messages || []) {
    const follow = message.role === 'ASSISTANT' && isFollowUp(message)
    const reply = message.role === 'ASSISTANT' && isReply(message)
    let numberLabel = ''
    if (message.role === 'ASSISTANT' && !follow && !reply) {
      if ('questionIndex' in message && Number.isInteger(message.questionIndex) && message.questionIndex >= 0) {
        mainSeq = message.questionIndex + 1
      } else {
        mainSeq += 1
      }
      numberLabel = `第 ${mainSeq} 题`
    }
    map.set(message.id, {
      numberLabel,
      followUp: follow,
      reply,
      hasCode: Boolean(message.hasCodeEvidence),
      timeLabel: formatValidTime(message.createdAt),
    })
  }
  return map
})

const mainQuestions = computed(() => {
  const list: { id: string; index: number; label: string; preview: string; followCount: number }[] = []
  let current: { id: string; index: number; label: string; preview: string; followCount: number } | null = null
  for (const message of session.value?.messages || []) {
    const meta = messageMetaMap.value.get(message.id)
    if (message.role === 'ASSISTANT' && meta?.numberLabel) {
      current = {
        id: message.id,
        index: list.length + 1,
        label: meta.numberLabel,
        preview: truncateText(message.content, 26),
        followCount: 0,
      }
      list.push(current)
    } else if (message.role === 'ASSISTANT' && meta?.followUp && current) {
      current.followCount += 1
    }
  }
  return list
})

const followUpTotal = computed(() =>
  (session.value?.messages || []).filter(message => message.role === 'ASSISTANT' && isFollowUp(message)).length,
)

function jumpToMessage(id: string) {
  activeJumpId.value = id
  const target = Array.from(streamRef.value?.querySelectorAll<HTMLElement>('[data-message-id]') || [])
    .find(element => element.dataset.messageId === id)
  if (!target) return
  target.scrollIntoView?.({ behavior: 'smooth', block: 'center' })
  target.focus({ preventScroll: true })
}

watch([() => route.params.id, () => props.source, reload], async ([id, source], _, onCleanup) => {
  let current = true
  onCleanup(() => { current = false })
  session.value = null
  activeJumpId.value = ''
  loading.value = true
  error.value = ''
  try {
    const result = source === 'interview' ? await getSession(String(id)) : await request<Session>(`/sessions/${encodeURIComponent(String(id))}`)
    if (current) session.value = result
  } catch (e) {
    if (current) error.value = errorMessage(e)
  } finally {
    if (current) loading.value = false
  }
}, { immediate: true })
</script>

<template>
  <div class="page replay-page">
    <div v-if="loading" class="replay-simple-head">
      <div class="page-heading">
        <h1>对话回放</h1>
        <p>回看当时的提问与回答。</p>
      </div>
      <RouterLink to="/history" class="btn btn-glass">
        <ArrowLeft :size="16" aria-hidden="true" />返回面试历史
      </RouterLink>
    </div>

    <LoadingState v-if="loading" label="正在加载原始对话…" />

    <template v-else-if="error">
      <div class="replay-simple-head">
        <div class="page-heading">
          <h1>对话回放</h1>
          <p>回看当时的提问与回答。</p>
        </div>
        <RouterLink to="/history" class="btn btn-glass">
          <ArrowLeft :size="16" aria-hidden="true" />返回面试历史
        </RouterLink>
      </div>
      <Notice :message="error" kind="error">
        <button type="button" class="btn btn-glass btn-sm replay-retry" @click="reload++">重新加载</button>
      </Notice>
    </template>

    <template v-else-if="session">
      <!-- 棱面磨砂玻璃首屏 -->
      <header class="plate replay-summary" aria-label="本场面试信息">
        <div class="replay-summary-top">
          <RouterLink to="/history" class="btn btn-glass btn-sm replay-back">
            <ArrowLeft :size="15" aria-hidden="true" />返回面试历史
          </RouterLink>
          <RouterLink v-if="reportHref" :to="reportHref" class="btn btn-ink btn-sm replay-report-cta">
            查看复盘 <ArrowUpRight :size="15" aria-hidden="true" />
          </RouterLink>
        </div>

        <div class="replay-summary-main">
          <div class="replay-title-block">
            <span class="replay-eyebrow">对话回放</span>
            <h1>{{ session.role }}</h1>
            <div class="replay-badges">
              <span class="badge badge-gray">{{ modeLabel }}</span>
              <span v-if="levelLabel" class="badge badge-gray">{{ levelLabel }}</span>
              <span v-if="sessionCreatedLabel" class="badge badge-gray mono">{{ sessionCreatedLabel }}</span>
              <span v-if="session.mock" class="badge badge-orange">Mock 测试</span>
            </div>
          </div>

          <dl class="replay-metrics" aria-label="回放统计">
            <div>
              <dt>已回答</dt>
              <dd class="num">{{ answerCount }}</dd>
            </div>
            <div v-if="mainQuestions.length">
              <dt>主问题</dt>
              <dd class="num">{{ mainQuestions.length }}</dd>
            </div>
            <div v-if="followUpTotal">
              <dt>追问</dt>
              <dd class="num">{{ followUpTotal }}</dd>
            </div>
          </dl>
        </div>
      </header>

      <Notice v-if="session.mock" kind="warning" message="Mock 测试面试：以下为合成对话记录。" />

      <div class="replay-workspace" :class="{ 'has-index': mainQuestions.length > 0 }">
        <details v-if="mainQuestions.length" class="plate replay-index" open>
          <summary class="replay-index-summary">
            <span>主问题索引</span>
            <span class="mono">{{ mainQuestions.length }}</span>
          </summary>
          <nav aria-label="主问题快速跳转" class="replay-index-list">
            <button
              v-for="item in mainQuestions"
              :key="item.id"
              type="button"
              class="replay-index-btn"
              :class="{ active: activeJumpId === item.id }"
              @click="jumpToMessage(item.id)"
            >
              <span class="mono replay-index-num">{{ String(item.index).padStart(2, '0') }}</span>
              <span class="replay-index-body">
                <span class="replay-index-title">{{ item.preview }}</span>
                <small v-if="item.followCount" class="replay-index-sub">含 {{ item.followCount }} 次追问</small>
              </span>
            </button>
          </nav>
        </details>

        <section ref="streamRef" class="plate chat-panel replay-stream" aria-label="原始对话流">
          <EmptyState
            v-if="!session.messages.length"
            title="暂无对话记录"
            description="这场面试尚未保存任何提问或回答。"
          />
          <ol v-else class="replay-messages" aria-label="原始面试对话">
            <li
              v-for="message in session.messages"
              :key="message.id"
              :data-message-id="message.id"
              tabindex="-1"
              class="message"
              :class="{
                user: message.role === 'USER',
                'is-followup': messageMetaMap.get(message.id)?.followUp,
                'is-active': activeJumpId === message.id,
              }"
            >
              <div
                class="avatar"
                :class="message.role === 'USER' ? 'is-user' : 'is-interviewer'"
                aria-hidden="true"
              >
                <User v-if="message.role === 'USER'" :size="16" />
                <Bot v-else :size="17" />
              </div>

              <div class="replay-message-body">
                <div class="message-meta">
                  <span class="replay-speaker">{{ speakerLabel(message) }}</span>
                  <span v-if="messageMetaMap.get(message.id)?.numberLabel" class="replay-pill is-q">
                    {{ messageMetaMap.get(message.id)?.numberLabel }}
                  </span>
                  <span v-if="messageMetaMap.get(message.id)?.followUp" class="replay-pill is-follow">追问</span>
                  <span v-if="messageMetaMap.get(message.id)?.hasCode" class="replay-pill is-code">
                    <Code2 :size="12" aria-hidden="true" />本题有源码依据
                  </span>
                  <time
                    v-if="messageMetaMap.get(message.id)?.timeLabel"
                    :datetime="message.createdAt"
                    class="mono replay-time"
                  >
                    {{ messageMetaMap.get(message.id)?.timeLabel }}
                  </time>
                </div>
                <div class="message-content">{{ message.content }}</div>
              </div>
            </li>
          </ol>
        </section>
      </div>
    </template>
  </div>
</template>

<style scoped>
.replay-page {
  display: grid;
  gap: 20px;
  max-width: 1360px;
  min-width: 0;
}

.replay-simple-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 20px;
}
.replay-simple-head .page-heading {
  margin-bottom: 0;
}
.replay-retry {
  display: inline-flex;
  margin-top: 10px;
}

/* 棱面首屏头部 */
.replay-summary {
  padding: 22px 28px 26px;
  display: grid;
  gap: 20px;
  min-width: 0;
}
.replay-summary-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
}
.replay-summary-main {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 24px;
}
.replay-title-block {
  min-width: 0;
  flex: 1 1 360px;
  display: grid;
  gap: 10px;
}
.replay-eyebrow {
  font-size: 12.5px;
  font-weight: 550;
  color: var(--ink-3);
  letter-spacing: 0.04em;
}
.replay-title-block h1 {
  font-size: clamp(24px, 2.8vw, 34px);
  line-height: 1.24;
  letter-spacing: -0.02em;
  color: var(--ink);
  word-break: keep-all;
  overflow-wrap: break-word;
}
.replay-badges {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}
.replay-metrics {
  display: flex;
  align-items: stretch;
  gap: 10px;
  margin: 0;
  flex-wrap: wrap;
}
.replay-metrics > div {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 86px;
  padding: 10px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.58);
  box-shadow: inset 0 0 0 1px rgba(30, 52, 72, 0.06);
}
.replay-metrics dt {
  font-size: 12px;
  color: var(--ink-3);
  white-space: nowrap;
}
.replay-metrics dd {
  margin: 0;
  font-size: 22px;
  line-height: 1.15;
  font-weight: 600;
  color: var(--ink);
}
:global([data-theme="room"]) .replay-metrics > div {
  background: rgba(210, 228, 244, 0.06);
  box-shadow: inset 0 0 0 1px rgba(210, 228, 244, 0.08);
}

/* 主体布局：可选左侧主问题索引 + 通透玻璃对话流 */
.replay-workspace {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 20px;
  align-items: start;
  min-width: 0;
}
.replay-workspace.has-index {
  grid-template-columns: 268px minmax(0, 1fr);
}

.replay-index {
  position: sticky;
  top: 86px;
  padding: 12px;
  border-radius: 20px;
  min-width: 0;
}
.replay-index-summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 6px 10px 8px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--ink-3);
  list-style: none;
  cursor: pointer;
}
.replay-index-summary::-webkit-details-marker {
  display: none;
}
.replay-index-list {
  display: grid;
  gap: 4px;
  max-height: calc(100dvh - 180px);
  overflow-y: auto;
}
.replay-index-btn {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  width: 100%;
  padding: 9px 10px;
  border: 0;
  border-radius: 12px;
  background: transparent;
  text-align: left;
  color: var(--ink-2);
  transition: background 0.15s var(--ease-ui), color 0.15s var(--ease-ui), box-shadow 0.15s var(--ease-ui);
}
.replay-index-btn:hover {
  background: rgba(255, 255, 255, 0.85);
  color: var(--ink);
}
.replay-index-btn.active {
  background: rgba(255, 255, 255, 0.96);
  color: var(--ink);
  box-shadow: 0 0 0 1px rgba(70, 163, 228, 0.35), 0 4px 12px -6px rgba(30, 52, 72, 0.2);
}
.replay-index-num {
  font-size: 11.5px;
  color: var(--ink-3);
  padding-top: 2px;
  flex: none;
}
.replay-index-body {
  display: grid;
  gap: 2px;
  min-width: 0;
}
.replay-index-title {
  font-size: 13px;
  line-height: 1.45;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}
.replay-index-sub {
  font-size: 11.5px;
  color: var(--ink-3);
}

/* 对话气泡流 */
.replay-stream {
  padding: 8px;
  min-width: 0;
}
.replay-messages {
  display: flex;
  flex-direction: column;
  gap: 22px;
  list-style: none;
  margin: 0;
  padding: 20px 18px;
}
.replay-messages .message {
  display: flex;
  gap: 12px;
  max-width: 92%;
  min-width: 0;
  border-radius: 18px;
  transition: box-shadow 0.2s var(--ease-ui);
}
.replay-messages .message:focus {
  outline: 2px solid var(--f3);
  outline-offset: 6px;
}
.replay-messages .message.is-active .message-content {
  box-shadow: 0 0 0 1.5px rgba(70, 163, 228, 0.48), 0 14px 28px -18px rgba(30, 52, 72, 0.28);
}
.replay-messages .message.user {
  align-self: flex-end;
  flex-direction: row-reverse;
}
.replay-message-body {
  min-width: 0;
  display: grid;
  gap: 6px;
}
.replay-messages .avatar {
  width: 34px;
  height: 34px;
  border-radius: 12px;
  flex-shrink: 0;
}
.replay-messages .avatar.is-interviewer {
  background: linear-gradient(155deg, rgba(70, 163, 228, 0.22), rgba(107, 60, 196, 0.14));
  color: var(--accent-ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.7);
}
.replay-messages .avatar.is-user {
  background: linear-gradient(155deg, rgba(50, 61, 72, 0.14), rgba(20, 26, 33, 0.08));
  color: var(--ink);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.6);
}
.replay-messages .message-meta {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 8px;
  margin-bottom: 0;
  font-size: 12px;
  color: var(--ink-3);
}
.replay-messages .message.user .message-meta {
  justify-content: flex-end;
}
.replay-speaker {
  font-weight: 600;
  color: var(--ink-2);
}
.replay-time {
  font-size: 11.5px;
  color: var(--ink-3);
}
.replay-pill {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 1px 8px;
  border-radius: 99px;
  font-size: 11.5px;
  font-weight: 550;
  line-height: 1.5;
  white-space: nowrap;
}
.replay-pill.is-q {
  background: rgba(70, 163, 228, 0.12);
  color: var(--accent-ink);
}
.replay-pill.is-follow {
  background: rgba(107, 60, 196, 0.12);
  color: var(--f4);
}
.replay-pill.is-code {
  background: rgba(11, 138, 112, 0.11);
  color: var(--success);
}

.replay-messages .message-content {
  font-size: 14.5px;
  line-height: 1.85;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  word-break: break-word;
  max-width: 72ch;
  padding: 14px 18px;
  border-radius: 18px;
  border-top-left-radius: 6px;
  color: var(--ink);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.92), rgba(248, 251, 253, 0.78));
  border: 0;
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(30, 52, 72, 0.07),
    0 10px 24px -18px rgba(30, 52, 72, 0.24);
}
.replay-messages .message.is-followup .message-content {
  background: linear-gradient(180deg, rgba(251, 249, 255, 0.92), rgba(246, 244, 252, 0.78));
  box-shadow:
    inset 0 1px 0 #fff,
    0 0 0 1px rgba(107, 60, 196, 0.15),
    0 10px 24px -18px rgba(60, 35, 100, 0.2);
}
.replay-messages .message.user .message-content {
  border-radius: 18px;
  border-top-right-radius: 6px;
  background: linear-gradient(180deg, rgba(235, 241, 246, 0.92), rgba(226, 234, 241, 0.78));
  box-shadow:
    inset 0 1px 0 rgba(255, 255, 255, 0.78),
    0 0 0 1px rgba(30, 52, 72, 0.09);
}
:global([data-theme="room"]) .replay-messages .message-content {
  background: linear-gradient(180deg, rgba(32, 42, 52, 0.88), rgba(22, 30, 38, 0.86));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.08), 0 0 0 1px rgba(200, 222, 240, 0.1);
}
:global([data-theme="room"]) .replay-messages .message.user .message-content {
  background: linear-gradient(180deg, rgba(70, 163, 228, 0.18), rgba(40, 90, 130, 0.14));
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.08), 0 0 0 1px rgba(70, 163, 228, 0.22);
}

@media (max-width: 960px) {
  .replay-workspace.has-index {
    grid-template-columns: minmax(0, 1fr);
  }
  .replay-index {
    position: static;
  }
  .replay-index-list {
    display: flex;
    overflow-x: auto;
    gap: 8px;
    max-height: none;
    padding: 0 14px 4px 0;
    mask-image: linear-gradient(90deg, #000 0, #000 calc(100% - 24px), transparent 100%);
    -webkit-mask-image: linear-gradient(90deg, #000 0, #000 calc(100% - 24px), transparent 100%);
  }
  .replay-index-btn {
    flex: 0 0 210px;
    background: rgba(255, 255, 255, 0.56);
  }
}

@media (max-width: 768px) {
  .replay-summary {
    padding: 18px 20px 20px;
  }
  .replay-simple-head {
    flex-direction: column;
    align-items: flex-start;
    gap: 12px;
  }
  .replay-back,
  .replay-report-cta,
  .replay-retry,
  .replay-index-summary,
  .replay-index-btn {
    min-height: 44px;
  }
  .replay-messages {
    padding: 16px 12px;
    gap: 18px;
  }
  .replay-messages .message {
    max-width: 100%;
  }
}

@media (max-width: 600px) {
  .replay-summary {
    padding: 16px;
  }
  .replay-summary-top {
    width: 100%;
  }
  .replay-metrics {
    width: 100%;
  }
  .replay-metrics > div {
    flex: 1 1 calc(33% - 8px);
    min-width: 78px;
  }
  .replay-stream {
    padding: 2px;
  }
  .replay-messages .message {
    gap: 8px;
  }
  .replay-messages .avatar {
    width: 28px;
    height: 28px;
    border-radius: 9px;
  }
  .replay-messages .message-content {
    padding: 12px 14px;
  }
}
</style>
