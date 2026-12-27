<script setup lang="ts">
import { computed } from 'vue'
import type { SourceCodeSnapshot, SourceQuestion, CodeEvidence } from '../../source-code'
const props = defineProps<{ source?: SourceCodeSnapshot | null; review?: boolean; questions?: SourceQuestion[] }>()
const labels: Record<string, string> = { PENDING: '等待读取', READING: '正在读取', READY: '读取成功', PARTIAL: '部分可用', FAILED: '读取失败', SKIPPED: '仅使用项目资料' }
const rows = computed(() => (props.questions || []).map(question => ({ ...question, evidence: (props.source?.evidence || []).filter(item => item.verified && question.codeEvidenceIds.includes(item.id)) })).filter(question => question.evidence.length))
function link(item: CodeEvidence) {
  const source = props.source
  if (!source?.commitSha || !/^[a-f0-9]{40}$/.test(source.commitSha) || !/^[a-zA-Z0-9-]+\/[a-zA-Z0-9_.-]+$/.test(source.repository)) return undefined
  if (item.path.split('/').some(part => !part || part === '.' || part === '..') || /[\\\u0000-\u001f]/.test(item.path)) return undefined
  return `https://github.com/${source.repository}/blob/${source.commitSha}/${item.path.split('/').map(encodeURIComponent).join('/')}#L${item.startLine}-L${item.endLine}`
}
function tokens(line: string) {
  return line.split(/(\b(?:public|private|protected|class|interface|return|throw|new|void|if|else|try|catch|const|let|function|async|await|import|from|export|def|None|true|false|null)\b|"[^"\n]*"|'[^'\n]*')/g).map((text, index) => ({ text, highlighted: index % 2 === 1 }))
}
</script>
<template>
  <section v-if="source" class="source-code panel" aria-label="本场源码依据">
    <div class="heading-row"><h3>{{ review ? '源码依据' : '本场仓库' }}</h3><span class="badge">{{ labels[source.status] || '状态待确认' }}</span></div>
    <p class="tiny source-identity">{{ source.repository }}<span v-if="source.commitSha"> · 代码版本 {{ source.commitSha.slice(0, 12) }}</span></p>
    <p v-if="source.error" class="form-help">{{ source.error }}</p>
    <p v-for="warning in source.warnings || []" :key="warning" class="form-help">{{ warning }}</p>
    <p v-if="!review && ['READY', 'PARTIAL'].includes(source.status)" class="form-help">本场已锁定代码版本，源码依据在复盘中查看。</p>
    <template v-if="review">
      <details v-for="(row, index) in rows" :key="index" class="source-question"><summary>{{ row.question }}</summary>
        <article v-for="item in row.evidence" :key="item.id" class="source-fragment">
          <a v-if="link(item)" :href="link(item)" target="_blank" rel="noopener noreferrer" class="text-link">{{ item.path }} · 第 {{ item.startLine }}～{{ item.endLine }} 行</a>
          <pre class="source-code-block"><code><span v-for="(line, index) in item.snippet.split('\n')" :key="index" class="code-line" :data-line="item.startLine + index"><span v-for="(token, part) in tokens(line)" :key="part" :class="{ 'code-keyword': token.highlighted }">{{ token.text }}</span>{{ index < item.snippet.split('\n').length - 1 ? '\n' : '' }}</span></code></pre>
        </article>
      </details>
      <p v-if="!rows.length" class="form-help">本场没有已展示问题的源码引用。</p>
    </template>
  </section>
</template>
<style scoped>
.source-code { margin-block: 12px; min-width: 0; }
.source-code .heading-row { margin-bottom: 8px; }
.source-code h3 { color: var(--ink); font-size: 13.5px; }
.source-identity, .source-fragment a { font-family: var(--mono); overflow-wrap: anywhere; color: var(--ink-2); }
.source-question { border-top: 1px solid var(--line); margin-top: 12px; padding-top: 10px; }
.source-question summary { min-height: 34px; line-height: 1.65; color: var(--ink); font-weight: 550; }
.source-fragment { margin-top: 12px; min-width: 0; }
.source-fragment a {
  display: inline-block;
  font-size: 12px;
  background: var(--surface-soft);
  border: 1px solid var(--line);
  color: var(--accent);
  padding: 4px 10px;
  border-radius: 8px;
}
.source-fragment pre {
  background: rgba(244, 248, 251, 0.85);
  border: 1px solid var(--line);
  border-radius: 12px;
  padding: 12px 10px;
  font: 12.5px / 1.8 var(--mono);
  color: var(--ink);
  margin-top: 8px;
  overflow: auto;
  white-space: pre;
}
:global(:root[data-theme="room"]) .source-fragment pre {
  background: rgba(12, 17, 22, 0.86);
  border-color: rgba(200, 222, 240, 0.1);
  color: #d6e0e8;
}
.code-line { display: block; padding-left: 44px; position: relative; min-height: 1.8em; white-space: pre; }
.code-line::before {
  content: attr(data-line);
  position: absolute;
  left: 0;
  width: 32px;
  text-align: right;
  color: var(--ink-3);
  border-right: 1px solid var(--line);
  padding-right: 8px;
  user-select: none;
}
.code-keyword { color: var(--accent-ink); font-weight: 600; }
:global(:root[data-theme="room"]) .code-keyword { color: #8cc3ee; }
</style>
