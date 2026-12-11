<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue';
import { useRoute } from 'vue-router';
import AuthFrame from '../components/AuthFrame.vue';
import { useServices } from '../core/services';
import { validateRegistration } from '../utils/security';
import { errorText } from '../types';
const s = useServices(), t = s.t, route = useRoute();
const form = reactive({ username: '', phonenumber: '', password: '', confirmPassword: '', code: '', uuid: '', bindId: typeof route.query.bindId === 'string' ? route.query.bindId : undefined });
const agree = ref(false), busy = ref(false), error = ref(''), captcha = ref(''), enabled = ref(true);
async function loadCaptcha() { try { const value = await s.api.captcha(); enabled.value = value.captchaEnabled !== false; captcha.value = value.img ? 'data:image/gif;base64,' + value.img : ''; form.uuid = value.uuid ?? ''; } catch { error.value = t('auth.captchaUnavailable'); } }
async function submit() {
  const validation = enabled.value && !form.code ? 'validation.required' : validateRegistration(form.username,form.phonenumber,form.password,form.confirmPassword);
  if (validation || !agree.value) { error.value = t(validation ?? 'auth.privacyRequired'); return; }
  busy.value = true;
  try { await (form.bindId ? s.api.bindRegister(form) : s.api.register(form)); s.ui.success(t('auth.registered')); await s.router.replace('/login'); }
  catch (cause) { error.value = errorText(cause); await loadCaptcha(); } finally { busy.value = false; }
}
onMounted(loadCaptcha);
</script>
<template><AuthFrame :title="t('auth.register')"><el-alert v-if="error" :title="error" type="error" :closable="false" /><el-form label-position="top" @submit.prevent="submit">
<el-form-item v-for="item in (['username','phonenumber','password','confirmPassword'] as const)" :key="item" :label="item === 'phonenumber' ? t('auth.phone') : t('auth.' + item)" required><el-input v-model="form[item]" :type="item.toLowerCase().includes('password') ? 'password' : 'text'" :show-password="item.toLowerCase().includes('password')" :autocomplete="item === 'username' ? 'username' : item === 'phonenumber' ? 'tel' : 'new-password'" /></el-form-item>
<el-form-item v-if="enabled" :label="t('auth.captcha')" required><div class="captcha-row"><el-input v-model="form.code" autocomplete="off" /><button class="captcha-button" type="button" :aria-label="t('auth.refreshCaptcha')" @click="loadCaptcha"><img v-if="captcha" :src="captcha" :alt="t('auth.captcha')" /><span v-else>{{ t('app.retry') }}</span></button></div></el-form-item>
<el-checkbox v-model="agree">{{ t('auth.privacy') }}</el-checkbox><a href="https://fastbee.cn/privacy-policy.html" target="_blank" rel="noopener noreferrer">{{ t('auth.privacyLink') }}</a>
<el-button class="auth-submit" type="primary" native-type="submit" :loading="busy">{{ t('auth.register') }}</el-button></el-form><RouterLink to="/login">{{ t('auth.hasAccount') }}</RouterLink></AuthFrame></template>
