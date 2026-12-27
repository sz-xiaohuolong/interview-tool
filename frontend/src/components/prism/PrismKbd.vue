<script setup lang="ts">
defineProps<{ label?: string }>()
</script>

<template>
  <kbd class="kbd"><slot>{{ label }}</slot></kbd>
</template>
