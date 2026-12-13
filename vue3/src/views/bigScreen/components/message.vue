<script setup lang="ts">
import { onBeforeUnmount, onDeactivated, ref } from 'vue';
type Notice = { text?: string; type?: 'success' | 'warning' | 'info' | 'error' };
const notice = ref<Notice>();
let timer: ReturnType<typeof setTimeout> | undefined;
function destroy() { clearTimeout(timer); notice.value = undefined; }
function init(value: Notice) {
  destroy();
  notice.value = { text: value.text ?? '', type: value.type ?? 'success' };
  timer = setTimeout(destroy, 2000);
}
defineExpose({ init, destroy });
onDeactivated(destroy);
onBeforeUnmount(destroy);
</script>
<template><div v-if="notice" role="status" :class="notice.type">{{ notice.text }}</div></template>
<style scoped>
div { padding: 12px 20px; border-radius: 8px; color: #eef4ff; background: #142039; border-left: 4px solid #82a8ff; }
.success { border-color: #40d5ac; }
.warning { border-color: #f6c76b; }
.error { border-color: #ff8797; }
</style>
