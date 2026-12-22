<script setup lang="ts">
import { computed, onBeforeUnmount, ref } from 'vue';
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
    <el-result :icon="props.kind === 'denied' ? 'warning' : 'error'" :title="s.t('error.' + props.kind)"
               :sub-title="props.kind === 'denied' ? '' : callback ? s.t('auth.resumeCallback') : s.t('error.' + props.kind + 'Help')">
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
.error-page :deep(.el-result__extra) { display: flex; flex-wrap: wrap; gap: 12px; justify-content: center; }
.error-page :deep(.el-button + .el-button) { margin-left: 0; }
</style>
