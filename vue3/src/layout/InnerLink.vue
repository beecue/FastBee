<script setup lang="ts">
import { computed } from 'vue';
import { useRoute } from 'vue-router';
import { safeExternal } from '../utils/security';
import { useServices } from '../core/services';
const route = useRoute(), s = useServices(), link = computed(() => safeExternal(route.meta.external ?? route.meta.link));
</script>
<template><section class="page-card"><h1>{{ s.t('error.external') }}</h1><a v-if="link" :href="link" target="_blank" rel="noopener noreferrer">{{ s.t('error.openExternal') }}</a><iframe v-if="link" class="external-frame" :src="link" :title="s.t('error.external')" referrerpolicy="strict-origin-when-cross-origin" allowfullscreen /><el-alert v-else :title="s.t('error.externalInvalid')" type="error" :closable="false" /></section></template>

<style scoped>.external-frame{display:block;width:100%;height:calc(100dvh - 240px);min-height:400px;border:0;margin-top:16px}</style>
