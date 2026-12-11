<script setup lang="ts">
import { Refresh, Search } from '@element-plus/icons-vue';
import { useServices } from '../core/services';
defineProps<{ showSearch: boolean }>(); defineEmits<{ 'update:showSearch': [value: boolean]; refresh: [] }>();
const s = useServices();
</script>
<template><div class="toolbar"><el-button circle :icon="Search" :aria-label="s.t('app.filter')" :title="s.t('app.filter')" @click="$emit('update:showSearch', !showSearch)" /><el-button circle :icon="Refresh" :aria-label="s.t('app.refresh')" :title="s.t('app.refresh')" @click="$emit('refresh')" /></div></template>
