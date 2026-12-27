<script setup lang="ts">
withDefaults(defineProps<{ index?: number; color?: string }>(), { index: 0 })
</script>

<template>
  <span class="facet-tag">
    <i :style="{ background: color || `var(--f${((index % 5) + 5) % 5})` }" aria-hidden="true" />
    <slot />
  </span>
</template>
