<script setup lang="ts">
import { ref } from 'vue';
import { useRoute } from 'vue-router';
import { useServices } from '../core/services';
import { safeRedirect } from '../utils/security';
const props = defineProps<{ kind: 'notFound' | 'denied' | 'session' }>(), s = useServices(), route = useRoute(), busy = ref(false);
async function retry() { busy.value = true; try { await s.ensureInfo(); if (s.user.needChangePwd) await s.router.replace('/change-password'); else { await s.ensureMenus(); await s.router.replace(safeRedirect(route.query.redirect)); } } catch { /* 请求层已展示错误，保留重试入口。 */ } finally { busy.value = false; } }
</script>
<template><main class="error-page"><el-result :icon="props.kind === 'denied' ? 'warning' : 'error'" :title="s.t('error.' + props.kind)" :sub-title="props.kind === 'denied' ? '' : s.t('error.' + props.kind + 'Help')"><template #extra><el-button v-if="props.kind === 'session'" type="primary" :loading="busy" @click="retry">{{ s.t('app.retry') }}</el-button><el-button v-else type="primary" @click="s.router.replace('/index')">{{ s.t('app.home') }}</el-button><el-button v-if="s.user.token" @click="s.logout">{{ s.t('app.logout') }}</el-button></template></el-result></main></template>
