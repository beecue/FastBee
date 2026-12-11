<script setup lang="ts">
import { computed } from 'vue';
import type { DictValue } from '../types';
const props = defineProps<{ options: DictValue[]; value: string | number }>();
const item = computed(() => props.options.find(v => String(v.dictValue) === String(props.value)));
const type = computed(() => { const value = item.value?.listClass; return value === 'success' || value === 'warning' || value === 'danger' || value === 'info' || value === 'primary' ? value : 'info'; });
</script>
<template><el-tag :type="type">{{ item?.dictLabel ?? value }}</el-tag></template>
