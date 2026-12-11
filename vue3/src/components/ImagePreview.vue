<script setup lang="ts">
import { computed } from 'vue';
import { useServices } from '../core/services';
import { text } from '../types/admin';
import { safeExternal } from '../utils/security';
const props=defineProps<{value:unknown}>(),s=useServices();
const images=computed(()=>text(props.value).split(',').map(value=>value.trim()).map(value=>value.startsWith('/profile/')?s.http.baseURL.replace(/\/$/,'')+value:safeExternal(value)??'').filter(Boolean));
</script>
<template><el-image v-if="images.length" :src="images[0]" :preview-src-list="images" :initial-index="0" :alt="s.t('app.preview')" preview-teleported fit="cover" style="width:50px;height:50px" /></template>
