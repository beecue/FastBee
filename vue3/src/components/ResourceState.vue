<script setup lang="ts">
import type { LoadStatus } from '../types';
import { useServices } from '../core/services';
defineProps<{ status: LoadStatus; error?: string }>();
defineEmits<{ retry: [] }>();
const s = useServices();
</script>
<template><slot v-if="status === 'success'" /><el-skeleton v-else-if="status === 'idle' || status === 'loading'" :rows="3" :aria-label="s.t('app.loading')" />
<el-empty v-else-if="status === 'empty'" :description="s.t('app.empty')" /><el-result v-else :icon="status === 'forbidden' ? 'warning' : 'error'" :title="s.t('app.' + status)" :sub-title="error"><template #extra><el-button v-if="status === 'error'" @click="$emit('retry')">{{ s.t('app.retry') }}</el-button></template></el-result></template>
