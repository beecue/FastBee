<script setup lang="ts">
import {computed} from 'vue';
import {hasAnyPermission} from '../utils/security';
import {useServices} from '../core/services';
import IFrame from './iFrame/index.vue';
const props=defineProps<{path:string;title:string;permission:string}>(),s=useServices();
const allowed=computed(()=>!!s.user.token&&s.user.ready&&!s.user.needChangePwd&&hasAnyPermission(s.user.permissions,[props.permission]));
const target=computed(()=>s.http.baseURL.replace(/\/$/,'')+props.path);
</script>
<template><section class="page-card embedded-admin"><div class="page-heading"><h1>{{s.t(title)}}</h1><a v-if="allowed" :href="target" target="_blank" rel="noopener noreferrer">{{s.t('error.openExternal')}}</a></div><el-result v-if="!allowed" icon="warning" :title="s.t('request.forbidden')"/><IFrame v-if="allowed" :key="s.user.epoch" :src="target" :title="s.t(title)" referrerpolicy="same-origin"/></section></template>
<style scoped>.embedded-admin{min-height:480px}</style>
