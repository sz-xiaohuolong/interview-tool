<script setup lang="ts">
import { ref } from 'vue'
import { training, writeTraining, ApiError } from '../../api/training'
const props = defineProps<{ error: ApiError | null }>(), emit = defineEmits<{ recovered: [] }>()
const operation = ref<{ id: string; state: string; generation: number } | null>(null), busy = ref(false), message = ref('')
async function inspect() { if (!props.error?.operationId) return; busy.value = true; try { operation.value = await training(`/operations/${props.error.operationId}`); if (operation.value?.state === 'SUCCEEDED') { message.value = '已找到保存的结果，正在载入。'; emit('recovered') } } catch (e) { message.value = e instanceof Error ? e.message : '读取操作失败' } finally { busy.value = false } }
async function retry() { if (!operation.value) return; busy.value = true; try { await writeTraining(`/operations/${operation.value.id}/retry`, { expectedGeneration: operation.value.generation }); message.value = '评估已恢复，请查看保存的结果。'; emit('recovered') } catch (e) { message.value = e instanceof Error ? e.message : '重试失败'; await inspect() } finally { busy.value = false } }
</script>
<template>
  <section v-if="error?.operationId" class="panel training-flow model-recovery-card" aria-label="模型操作恢复">
    <div class="recovery-head">
      <h3>提交已保存，查看评估状态</h3>
      <p>重试可能再次调用模型服务并产生费用。不会修改已封存的原文。</p>
    </div>
    <div class="recovery-actions">
      <button class="btn btn-secondary" :disabled="busy" @click="inspect">查看本次操作</button>
      <template v-if="operation">
        <span class="recovery-status badge badge-gray">
          {{ { RUNNING: '执行中', SUCCEEDED: '已完成', FAILED: '失败', INTERRUPTED: '中断' }[operation.state] || operation.state }} · 第 <span class="mono">{{ operation.generation + 1 }}</span> 次执行
        </span>
        <button v-if="['FAILED', 'INTERRUPTED'].includes(operation.state)" class="btn btn-primary" :disabled="busy" @click="retry">确认重试未完成的评估</button>
      </template>
    </div>
    <p v-if="message" role="status" class="recovery-message">{{ message }}</p>
  </section>
</template>

<style scoped>
.model-recovery-card {
  margin-bottom: 16px;
  border-color: rgba(219, 158, 34, 0.34);
  background: linear-gradient(180deg, rgba(255, 250, 238, 0.9), rgba(255, 255, 255, 0.72));
}
.recovery-head h3 {
  font-size: 15px;
  color: var(--ink);
  margin-bottom: 4px;
}
.recovery-head p {
  font-size: 13.5px;
  color: var(--ink-2);
}
.recovery-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
}
.recovery-status {
  margin: 0;
}
.recovery-message {
  font-size: 13.5px;
  color: var(--accent-ink);
}
</style>
