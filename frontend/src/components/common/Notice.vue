<script setup lang="ts">
import { CircleAlert, Info } from 'lucide-vue-next'
defineProps<{ message?: string; kind?: 'error' | 'warning' | 'info' }>()
</script>
<template>
  <div v-if="message" class="notice" :class="kind" :role="kind === 'error' ? 'alert' : 'status'">
    <CircleAlert v-if="kind === 'error' || kind === 'warning'" :size="17" aria-hidden="true" />
    <Info v-else :size="17" aria-hidden="true" />
    <div>{{ message }}<slot /></div>
  </div>
</template>
