<script setup lang="ts">
import { onMounted, ref, reactive } from 'vue';
import { useRoute } from 'vue-router';
import AuthFrame from '../components/AuthFrame.vue';
import { useServices } from '../core/services';
import { safeRedirect } from '../utils/security';
import { errorText } from '../types';
const s = useServices(), route = useRoute(), t = s.t;
const form = reactive({ username: '', password: '', code: '', uuid: '', bindId: '' });
const remember = ref(false), busy = ref(false), captchaEnabled = ref(true), captcha = ref(''), error = ref(''), binding = ref(false);
async function loadCaptcha() {
  try { const result = await s.api.captcha(); captchaEnabled.value = result.captchaEnabled !== false; captcha.value = result.img ? 'data:image/gif;base64,' + result.img : ''; form.uuid = result.uuid ?? ''; } catch { error.value = t('auth.captchaUnavailable'); }
}
async function finish() { await s.router.replace(s.user.needChangePwd ? '/change-password' : safeRedirect(route.query.redirect)); }
async function submit() {
  error.value = '';
  if (!form.username || !form.password || (captchaEnabled.value && !form.code)) { error.value = t('validation.required'); return; }
  busy.value = true;
  try {
    await s.login({ username: form.username, password: form.password, code: form.code, uuid: form.uuid, bindId: form.bindId || undefined }, binding.value);
    try { await s.remembered.save(form.username, form.password, remember.value); } catch { s.ui.warning(t('auth.rememberUnavailable')); }
    await finish();
  } catch (cause) { error.value = errorText(cause); await loadCaptcha(); } finally { busy.value = false; }
}
function wechat() { window.location.assign(s.http.baseURL.replace(/\/$/, '') + '/auth/render/wechat_open_web'); }
onMounted(async () => {
  const saved = await s.remembered.load();
  if (saved) { form.username = saved.username; form.password = saved.password; remember.value = true; }
  const bindId = typeof route.query.bindId === 'string' ? route.query.bindId : '';
  try {
    if (typeof route.query.errorId === 'string') { const result = await s.api.loginError(route.query.errorId); error.value = result.msg ?? t('auth.loginFailed'); }
    if (bindId) { const result = await s.api.checkBind(bindId); form.bindId = bindId; binding.value = result.bindAccount !== false; }
    if (typeof route.query.loginId === 'string') { busy.value = true; await s.socialLogin(route.query.loginId); await finish(); return; }
  } catch (cause) { error.value = errorText(cause); } finally { busy.value = false; }
  await loadCaptcha();
});
</script>
<template><AuthFrame :title="binding ? t('auth.bind') : t('auth.login')">
<el-alert v-if="error" :title="error" type="error" :closable="false" role="alert" />
<el-form label-position="top" @submit.prevent="submit">
<el-form-item :label="t('auth.username')" required><el-input v-model="form.username" name="username" autocomplete="username" maxlength="30" /></el-form-item>
<el-form-item :label="t('auth.password')" required><el-input v-model="form.password" name="password" type="password" show-password autocomplete="current-password" /></el-form-item>
<el-form-item v-if="captchaEnabled" :label="t('auth.captcha')" required><div class="captcha-row"><el-input v-model="form.code" autocomplete="off" /><button type="button" class="captcha-button" :aria-label="t('auth.refreshCaptcha')" @click="loadCaptcha"><img v-if="captcha" :src="captcha" :alt="t('auth.captcha')" /><span v-else>{{ t('app.retry') }}</span></button></div></el-form-item>
<el-checkbox v-model="remember">{{ t('auth.remember') }}</el-checkbox>

<el-button native-type="submit" type="primary" :loading="busy" class="auth-submit">{{ t('auth.login') }}</el-button>
</el-form><div class="auth-links"><RouterLink :to="{ path: '/register', query: { bindId: form.bindId || undefined } }">{{ t('auth.register') }}</RouterLink></div>
<div class="auth-links"><el-button link @click="wechat">{{ t('auth.wechat') }}</el-button></div>
</AuthFrame></template>
