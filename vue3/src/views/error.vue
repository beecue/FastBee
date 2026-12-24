<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue';
import { Lock, Search, Warning } from '@element-plus/icons-vue';
import { useRoute } from 'vue-router';
import { useServices } from '../core/services';
import { errorText } from '../types';
import { pendingCallback } from '../router/guard';
import { safeRedirect } from '../utils/security';
const props = defineProps<{ kind: 'notFound' | 'denied' | 'session' }>(), s = useServices(), route = useRoute(), busy = ref(false);
const controller = new AbortController();
onBeforeUnmount(() => controller.abort());

const owner = s.user.epoch;
const cancelled = ref(false);
const callback = computed(() => cancelled.value ? undefined : pendingCallback(route.redirectedFrom, s.user.epoch));

async function retry(cancel = false) {
  if (busy.value || !s.user.token) return;
  if (cancel) cancelled.value = true;
  const epoch = s.user.epoch, { signal } = controller;
  const current = () => !signal.aborted && s.user.epoch === epoch && !!s.user.token;
  const redirect = owner === epoch ? safeRedirect(route.query.redirect) : '/index';
  busy.value = true;
  try {
    await s.ensureInfo(signal);
    if (!current()) return;
    if (s.user.needChangePwd) {
      await s.router.replace({ path: '/change-password', query: { redirect } });
      return;
    }
    if (callback.value) {
      await s.router.replace(callback.value);
      return;
    }
    await s.ensureMenus(signal);
    if (current()) await s.router.replace(redirect);
  } catch (cause) {
    if (current() && !s.user.passwordRequiredByServer) s.ui.error(errorText(cause));
  } finally {
    busy.value = false;
  }
}
</script>
<template>
  <main class="error-page">
    <el-result :class="props.kind" :title="s.t('error.' + props.kind)"
               :sub-title="props.kind === 'denied' ? s.t('profileUi.deniedHelp') : callback ? s.t('auth.resumeCallback') : s.t('error.' + props.kind + 'Help')">
      <template #icon>
        <span class="error-icon" aria-hidden="true">
          <Lock v-if="props.kind === 'denied'" />
          <Search v-else-if="props.kind === 'notFound'" />
          <Warning v-else />
        </span>
      </template>
      <template #extra>
        <template v-if="props.kind === 'session'">
          <el-button type="primary" :loading="busy" @click="retry()">{{ s.t('app.retry') }}</el-button>
          <el-button v-if="callback" data-action="cancel-callback" :disabled="busy" @click="retry(true)">{{ s.t('auth.cancelCallback') }}</el-button>
        </template>
        <el-button v-else type="primary" @click="s.router.replace('/index')">{{ s.t('app.home') }}</el-button>
        <el-button v-if="s.user.token" @click="s.logout">{{ s.t('app.logout') }}</el-button>
      </template>
    </el-result>
  </main>
</template>
<style scoped>
.error-page { grid-template-columns:minmax(0,1fr); overflow-wrap:anywhere }
.error-page .error-icon {
  display:grid;
  place-items:center;
  width:64px;
  height:64px;
  color:var(--fb-accent);
  background:var(--el-color-primary-light-9);
  border-radius:18px;
}
.error-page .denied .error-icon { color:var(--el-color-warning); background:var(--el-color-warning-light-9) }
.error-page .session .error-icon { color:var(--el-color-danger); background:var(--el-color-danger-light-9) }
.error-page .error-icon svg { width:32px; height:32px }
.error-page :deep(.el-result__title p) { font-weight:600; color:var(--fb-text); line-height:1.45 }
.error-page :deep(.el-result__subtitle p) { color:var(--fb-muted); line-height:1.65 }
.error-page :deep(.el-result__extra) { display: flex; flex-wrap: wrap; gap: 12px; justify-content: center; }
.error-page :deep(.el-button + .el-button) { margin-left: 0; }
@media(max-width:560px) {
  .error-page { padding:14px }
  .error-page :deep(.el-result) { padding:30px 18px }
  .error-page :deep(.el-result__extra) { gap:8px }
  .error-page :deep(.el-button) { min-height:38px; max-width:100%; white-space:normal }
}
</style>
