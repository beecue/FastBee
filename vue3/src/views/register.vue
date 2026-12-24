<script setup lang="ts">
import { reactive, ref } from 'vue';
import { Cellphone, Key, Lock, User } from '@element-plus/icons-vue';
import AuthFrame from '../components/AuthFrame.vue';
import { useServices } from '../core/services';
import { useAuthCallback } from '../core/auth-callback';
import { safeRedirect, validateRegistration } from '../utils/security';
import { errorText, isRecord } from '../types';

const s = useServices(), t = s.t;
const { binding, waiting, superseded, problem, retryable, retry, signal, ready, expired, error, busy,
  captcha, enabled, refreshing, captchaFailed, code, uuid, loadCaptcha } = useAuthCallback(s, true);
const form = reactive({ username: '', phonenumber: '', password: '', confirmPassword: '' });
const agree = ref(false);

async function submit() {
  if (!ready()) return;
  const validation = enabled.value && !code.value ? 'validation.required' :
    validateRegistration(form.username, form.phonenumber, form.password, form.confirmPassword);
  if (validation || !agree.value) { error.value = t(validation ?? 'auth.privacyRequired'); return; }
  const current = signal();
  const data = { ...form, code: code.value, uuid: uuid.value };
  busy.value = true;
  error.value = '';
  try {
    const result = binding.value
      ? await s.api.bindRegister({ ...data, bindId: binding.value }, current)
      : await s.api.register(data, current);
    if (result?.code !== 200) throw new Error(t('request.failed'));
    if (current.aborted) return;
    const signedIn = s.user.ready && !!s.user.token;
    s.ui.success(t(signedIn ? 'auth.registeredKeepSession' : 'auth.registered'));
    await s.router.replace(signedIn ? safeRedirect(s.router.currentRoute.value.query.redirect) : '/login');
  } catch (cause) {
    if (current.aborted) return;
    if (binding.value && isRecord(cause) && cause.code === 409) { expired(); return; }
    error.value = errorText(cause);
    await loadCaptcha();
  } finally {
    if (!current.aborted) busy.value = false;
  }
}
</script>
<template>
  <AuthFrame registration :title="binding ? t('auth.linkRegister') : t('auth.register')"
             :waiting="waiting" :session-changed="superseded" :problem="problem" :retryable="retryable" @retry="retry">
    <el-alert v-if="error" :title="error" type="error" :closable="false" role="alert" />
    <el-form class="auth-compact" label-position="top" @submit.prevent="submit">
      <el-form-item v-for="item in (['username','phonenumber','password','confirmPassword'] as const)" :key="item"
                    :label="item === 'phonenumber' ? t('auth.phone') : t('auth.' + item)" required>
        <el-input v-model="form[item]" :type="item.toLowerCase().includes('password') ? 'password' : 'text'"
                  :placeholder="item === 'phonenumber' ? t('auth.phone') : t('auth.' + item)"
                  :prefix-icon="item === 'username' ? User : item === 'phonenumber' ? Cellphone : Lock"
                  :show-password="item.toLowerCase().includes('password')"
                  :autocomplete="item === 'username' ? 'username' : item === 'phonenumber' ? 'tel' : 'new-password'" />
      </el-form-item>
      <el-form-item v-if="enabled" :label="t('auth.captcha')" required>
        <div class="captcha-row">
          <el-input v-model="code" :prefix-icon="Key" :placeholder="t('auth.captcha')" autocomplete="off" />
          <button class="captcha-button" type="button" :disabled="busy || refreshing" :aria-label="t('auth.refreshCaptcha')" @click="loadCaptcha">
            <img v-if="captcha" :src="captcha" :alt="t('auth.captcha')" /><span v-else>{{ t('app.retry') }}</span>
          </button>
        </div>
      </el-form-item>
      <div class="privacy">
        <el-checkbox v-model="agree">{{ t('auth.privacy') }}</el-checkbox>
        <a href="https://fastbee.cn/privacy-policy.html" target="_blank" rel="noopener noreferrer">{{ t('auth.privacyLink') }}</a>
      </div>
      <el-button class="auth-submit" type="primary" native-type="submit" :loading="busy" :disabled="refreshing || captchaFailed">
        {{ binding ? t('auth.linkRegister') : t('auth.register') }}
      </el-button>
    </el-form>
  </AuthFrame>
</template>
<style scoped>
.privacy { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 10px; font-size: 14px; }
.privacy .el-checkbox { height: auto; min-height: 32px; white-space: normal; margin: 0; }
.privacy :deep(.el-checkbox__label) { line-height: 1.5; }
</style>
