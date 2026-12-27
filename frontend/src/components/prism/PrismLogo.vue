<script setup lang="ts">
withDefaults(defineProps<{ size?: number }>(), { size: 26 })
</script>

<template>
  <svg :width="size" :height="size" viewBox="0 0 32 32" aria-hidden="true" class="prism-logo-svg">
    <path d="M16 2.5 29.5 12.4 24.4 28.4H7.6L2.5 12.4Z" fill="var(--ink)" />
    <path d="M16 2.5 20.8 16.6 29.5 12.4Z" fill="#46A3E4" />
    <path d="M20.8 16.6 24.4 28.4H7.6Z" fill="var(--logo-pane)" />
    <path d="M20.8 16.6 29.5 12.4 24.4 28.4Z" fill="#6B3CC4" opacity=".85" />
  </svg>
</template>
