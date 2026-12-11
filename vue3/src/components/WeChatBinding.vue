<script setup lang="ts">
import { nextTick, ref } from 'vue';
import { useServices } from '../core/services';
import { loadScript } from '../utils/external-sdk';
import { safeExternal } from '../utils/security';
import { errorText } from '../types';
defineProps<{ linked: boolean }>(); const emit = defineEmits<{ changed: [] }>(), s = useServices(), open = ref(false), unbind = ref(false), error = ref(''), password = ref(''), busy = ref(false);
async function bind() { open.value = true; busy.value = true; error.value = ''; try {
  const response = await s.api.weChatParameters(); const value = response.data; if (!value || !safeExternal(value.redirectUri)) throw new Error(s.t('profile.qrError'));
  await loadScript('https://res.wx.qq.com/connect/zh_CN/htmledition/js/wxLogin.js','fastbee-wx-login'); await nextTick(); if (!open.value || !window.WxLogin) return;
  new window.WxLogin({ id:'fastbee-wechat-qr', appid:value.appid, scope:value.scope, redirect_uri:encodeURIComponent(value.redirectUri), state:value.state, style:s.preferences.dark ? 'white' : 'black' });
} catch { error.value = s.t('profile.qrError'); } finally { busy.value = false; } }
async function cancel() { if (!password.value) { error.value = s.t('validation.required'); return; } busy.value = true; try { await s.api.unbindWeChat({ password:password.value,verifyType:1,userPhone:'',smsCode:'' }); password.value = ''; unbind.value = false; emit('changed'); s.ui.success(s.t('profile.bindSuccess')); } catch (cause) { error.value = errorText(cause); } finally { busy.value = false; } }
</script>
<template><p>{{ linked ? s.t('profile.linked') : s.t('profile.unlinked') }}</p><el-button v-if="linked" type="danger" plain @click="unbind = true; error = ''">{{ s.t('profile.unbind') }}</el-button><el-button v-else type="primary" @click="bind">{{ s.t('profile.bind') }}</el-button>
<el-dialog v-model="open" :title="s.t('profile.wechat')" destroy-on-close><div v-loading="busy"><el-alert v-if="error" :title="error" type="error" :closable="false"><el-button @click="bind">{{ s.t('app.retry') }}</el-button></el-alert><div id="fastbee-wechat-qr" /></div></el-dialog>
<el-dialog v-model="unbind" :title="s.t('profile.unbind')" destroy-on-close @closed="password = ''"><p>{{ s.t('profile.unbindHelp') }}</p><el-alert v-if="error" :title="error" type="error" :closable="false" /><el-input v-model="password" type="password" show-password autocomplete="current-password" :aria-label="s.t('auth.password')" /><template #footer><el-button @click="unbind = false">{{ s.t('app.cancel') }}</el-button><el-button type="danger" :loading="busy" @click="cancel">{{ s.t('profile.unbind') }}</el-button></template></el-dialog></template>
