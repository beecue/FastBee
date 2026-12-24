<script setup lang="ts">
import { onMounted, ref, reactive } from 'vue';
import { Key, Lock, User } from '@element-plus/icons-vue';
import AuthFrame from '../components/AuthFrame.vue';
import { useServices } from '../core/services';
import { useAuthCallback } from '../core/auth-callback';
import { safeRedirect } from '../utils/security';
import { errorText, isRecord } from '../types';

const s = useServices(), t = s.t;
const { binding, waiting, superseded, problem, retryable, retry, signal, ready, finish, expired, error, busy,
  captcha, enabled: captchaEnabled, refreshing, captchaFailed, code, uuid, loadCaptcha } = useAuthCallback(s, false);
const form = reactive({ username: '', password: '' });
const remember = ref(false);

async function submit() {
  if (!ready()) return;
  error.value = '';
  if (!form.username || !form.password || (captchaEnabled.value && !code.value)) { error.value = t('validation.required'); return; }
  const current = signal();
  busy.value = true;
  try {
    const epoch = await s.login({ ...form, code: code.value, uuid: uuid.value, bindId: binding.value || undefined }, !!binding.value, current, remember.value);
    if (!current.aborted && epoch === s.user.epoch) await finish();
  } catch (cause) {
    if (current.aborted) return;
    if (binding.value && isRecord(cause) && cause.code === 409) {
      expired();
      form.password = '';
      // 使用已有的空标识失效页，刷新和后退都不能携带已消耗的绑定标识。
      await s.router.replace({ path: '/login', query: { bindId: '', redirect: returnTarget() } });
      return;
    }
    error.value = errorText(cause);
    await loadCaptcha();
  } finally { if (!current.aborted) busy.value = false; }
}
function returnTarget() {
  const target = s.router.currentRoute.value.query.redirect;
  return target ? safeRedirect(target) : undefined;
}
function wechat() { window.location.assign(s.http.baseURL.replace(/\/$/, '') + '/auth/render/wechat_open_web'); }
onMounted(async () => {
  const current = signal();
  const saved = await s.remembered.load();
  if (!current.aborted && saved && !form.username && !form.password) {
    form.username = saved.username; form.password = saved.password; remember.value = true;
  }
});
</script>
<template>
  <AuthFrame :title="binding ? t('auth.bind') : t('authUi.welcome')" :subtitle="binding ? undefined : t('authUi.signin')"
             :waiting="waiting" :session-changed="superseded" :problem="problem" :retryable="retryable" @retry="retry">
    <el-alert v-if="error" :title="error" type="error" :closable="false" role="alert" />
    <el-form class="auth-compact" label-position="top" @submit.prevent="submit">
      <el-form-item :label="t('auth.username')" required>
        <el-input v-model="form.username" :prefix-icon="User" :placeholder="t('auth.username')"
                  name="username" autocomplete="username" maxlength="30" />
      </el-form-item>
      <el-form-item :label="t('auth.password')" required>
        <el-input v-model="form.password" :prefix-icon="Lock" :placeholder="t('auth.password')"
                  name="password" type="password" show-password autocomplete="current-password" />
      </el-form-item>
      <el-form-item v-if="captchaEnabled" :label="t('auth.captcha')" required>
        <div class="captcha-row">
          <el-input v-model="code" :prefix-icon="Key" :placeholder="t('auth.captcha')" autocomplete="off" />
          <button type="button" class="captcha-button" :disabled="busy || refreshing" :aria-label="t('auth.refreshCaptcha')" @click="loadCaptcha">
            <img v-if="captcha" :src="captcha" :alt="t('auth.captcha')" /><span v-else>{{ t('app.retry') }}</span>
          </button>
        </div>
      </el-form-item>
      <el-checkbox v-model="remember">{{ t('auth.remember') }}</el-checkbox>
      <el-button native-type="submit" type="primary" :loading="busy" :disabled="refreshing || captchaFailed" class="auth-submit">
        {{ t('auth.login') }}
      </el-button>
    </el-form>
    <div class="auth-divider">{{ t('authUi.access') }}</div>
    <div class="auth-links login-options">
      <el-button link @click="wechat">
        <svg class="chat-icon" aria-hidden="true" width="20" height="20" viewBox="0 0 24 24" fill="currentColor">
          <path fill-rule="evenodd" d="M10 3c-5 0-9 3.3-9 7.4 0 2.3 1.2 4.3 3.4 5.7L3.6 19l3.3-1.6 2.8.4a7 7 0 0 1-.5-2.5c0-4 3.9-7.1 8.3-7.1l.9.1C17.5 5.2 14 3 10 3ZM6 9a1.1 1.1 0 1 1 2.2 0A1.1 1.1 0 0 1 6 9Zm5.8 0A1.1 1.1 0 1 1 14 9a1.1 1.1 0 0 1-2.2 0Z"/>
          <path fill-rule="evenodd" d="M17 9.6c-3.6 0-6.5 2.6-6.5 5.7S13.4 21 17 21l2-.3 2.7 1.3-.7-2.3a5.3 5.3 0 0 0 2.5-4.4c0-3.1-2.9-5.7-6.5-5.7Zm-3.1 4.5a.9.9 0 1 1 1.8 0 .9.9 0 0 1-1.8 0Zm4.4 0a.9.9 0 1 1 1.8 0 .9.9 0 0 1-1.8 0Z"/>
        </svg>
        {{ t('auth.wechat') }}
      </el-button>
      <span class="register-option">
        <User aria-hidden="true" />
        <RouterLink :to="{ path: '/register', query: { bindId: binding || undefined, redirect: returnTarget() } }">{{ t('auth.register') }}</RouterLink>
      </span>
    </div>
  </AuthFrame>
</template>
