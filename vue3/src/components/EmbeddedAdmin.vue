<script setup lang="ts">
import { computed,ref } from 'vue';
import { hasAnyPermission } from '../utils/security';
import { useServices } from '../core/services';
const props=defineProps<{path:string;title:string;permission:string}>(),s=useServices(),loading=ref(true),failed=ref(false);
const allowed=computed(()=>hasAnyPermission(s.user.permissions,[props.permission]));
const target=computed(()=>s.http.baseURL.replace(/\/$/,'')+props.path);
</script>
<template><section class="page-card embedded-admin"><div class="page-heading"><h1>{{s.t(title)}}</h1><a v-if="allowed" :href="target" target="_blank" rel="noopener noreferrer">{{s.t('error.openExternal')}}</a></div><el-result v-if="!allowed" icon="warning" :title="s.t('request.forbidden')" /><el-alert v-if="failed" :title="s.t('request.failed')" type="error" /><iframe v-if="allowed" v-loading="loading" :src="target" :title="s.t(title)" referrerpolicy="same-origin" @load="loading=false" @error="loading=false;failed=true" /></section></template>
<style scoped>.embedded-admin{height:calc(100vh - 190px);min-height:480px;display:flex;flex-direction:column}.embedded-admin iframe{flex:1;width:100%;border:0}</style>
