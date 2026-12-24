<script setup lang="ts">
import type { Component } from 'vue';
defineProps<{ icon: Component }>();
</script>

<template>
  <h3 class="editor-section">
    <el-icon aria-hidden="true"><component :is="icon" /></el-icon>
    <span><slot /></span>
  </h3>
</template>

<style scoped>
.editor-section {
  display:flex; align-items:center; gap:8px; margin:0 0 12px;
  font-size:14px; line-height:22px; font-weight:600; color:var(--fb-text); overflow-wrap:anywhere;
}
.el-icon {
  flex:0 0 20px; height:20px; border-radius:4px; font-size:14px;
  color:var(--fb-accent); background:var(--el-color-primary-light-9);
}
</style>
