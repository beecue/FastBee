<script setup lang="ts">
import {computed} from 'vue';
import {useRoute} from 'vue-router';
import {safeExternal} from '../utils/security';
import {useServices} from '../core/services';
import IFrame from '../components/iFrame/index.vue';
const props=defineProps<{src?:string;title?:string}>(),s=useServices(),route=useRoute(),link=computed(()=>safeExternal(props.src??route.meta.external??route.meta.link));
</script>
<template><section class="page-card"><div class="page-heading"><h1>{{title??s.t('error.external')}}</h1><a v-if="link" :href="link" target="_blank" rel="noopener noreferrer">{{s.t('error.openExternal')}}</a></div><IFrame v-if="link" :src="link" :title="title??s.t('error.external')"/><el-alert v-else :title="s.t('request.failed')" type="error"/></section></template>
