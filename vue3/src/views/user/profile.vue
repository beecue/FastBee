<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue';
import { useRoute } from 'vue-router';
import { useServices } from '../../core/services';
import { resource, loadResource } from '../../core/resources';
import type { ProfileResult } from '../../types';
import { errorText } from '../../types';
import ResourceState from '../../components/ResourceState.vue';
import AvatarUpload from '../../components/AvatarUpload.vue';
import PasswordForm from '../../components/PasswordForm.vue';
import WeChatBinding from '../../components/WeChatBinding.vue';
import defaultAvatar from '../../assets/avatar.jpg';
defineOptions({ name: 'Profile' });
const s = useServices(), t = s.t, route = useRoute(), profile = resource<ProfileResult>(), busy = ref(false), error = ref(''), tab = ref('details'), form = reactive({ nickName:'',phonenumber:'',email:'',sex:'2' });
async function load() { const epoch = s.user.epoch; await loadResource(profile, () => s.api.profile(), true, value => !value.data, () => epoch === s.user.epoch); if (profile.data?.data) { const user = profile.data.data; form.nickName = user.nickName ?? ''; form.phonenumber = user.phonenumber ?? ''; form.email = user.email ?? ''; form.sex = user.sex ?? '2'; } }
async function save() { error.value = ''; if (!form.nickName || (form.phonenumber && !/^\d{11}$/.test(form.phonenumber)) || (form.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email))) { error.value = t(!form.nickName ? 'validation.required' : form.phonenumber && !/^\d{11}$/.test(form.phonenumber) ? 'validation.phone' : 'validation.email'); return; } busy.value = true; const epoch = s.user.epoch; try { await s.api.updateProfile(form); if (s.user.epoch !== epoch) return; if (s.user.user) Object.assign(s.user.user,form); s.ui.success(t('profile.saved')); await load(); } catch (cause) { error.value = errorText(cause); } finally { busy.value = false; } }
let lastCallback = '';
async function callback() {
  const id = route.query.wxBindMsgId, epoch = s.user.epoch;
  if (route.path !== '/user/profile' || typeof id !== 'string' || id === lastCallback) return;
  lastCallback = id;
  try { const response = await s.api.bindingMessage(id); if (s.user.epoch !== epoch) return; s.ui.success(response.msg ?? t('profile.bindSuccess')); await load(); }
  catch { /* 请求层显示真实绑定错误。 */ }
  finally { if (s.user.epoch === epoch) { const query = { ...route.query }; delete query.wxBindMsgId; await s.router.replace({path:route.path,query,hash:route.hash}); } }
}
watch(() => route.query.wxBindMsgId, callback);
onMounted(async () => { await load(); await callback(); });

</script>
<template><div class="page-grid"><h1>{{ t('app.profile') }}</h1><div class="profile-grid"><section class="page-card"><div class="avatar-area"><el-avatar :size="100" :src="s.avatarUrl(s.user.user?.avatar) || defaultAvatar" /><AvatarUpload @saved="load" /></div><el-descriptions :column="1" border><el-descriptions-item :label="t('auth.username')">{{ s.user.user?.userName }}</el-descriptions-item><el-descriptions-item :label="t('auth.phone')">{{ profile.data?.data?.phonenumber ?? t('app.unknown') }}</el-descriptions-item><el-descriptions-item :label="t('profile.email')">{{ profile.data?.data?.email ?? t('app.unknown') }}</el-descriptions-item><el-descriptions-item :label="t('profile.department')">{{ profile.data?.data?.dept?.deptName ?? t('app.unknown') }}</el-descriptions-item><el-descriptions-item :label="t('profile.roles')">{{ profile.data?.roleGroup ?? t('app.unknown') }}</el-descriptions-item><el-descriptions-item :label="t('profile.posts')">{{ profile.data?.postGroup ?? t('app.unknown') }}</el-descriptions-item><el-descriptions-item :label="t('profile.created')">{{ profile.data?.data?.createTime ?? t('app.unknown') }}</el-descriptions-item></el-descriptions></section>
<section class="page-card"><ResourceState :status="profile.status" :error="profile.error" @retry="load"><el-tabs v-model="tab"><el-tab-pane name="details" :label="t('profile.edit')"><el-alert v-if="error" :title="error" type="error" :closable="false" /><el-form label-position="top" class="dialog-form" @submit.prevent="save"><el-form-item :label="t('profile.nickname')" required><el-input v-model="form.nickName" maxlength="30" /></el-form-item><el-form-item :label="t('auth.phone')"><el-input v-model="form.phonenumber" maxlength="11" /></el-form-item><el-form-item :label="t('profile.email')"><el-input v-model="form.email" maxlength="50" /></el-form-item><el-form-item :label="t('profile.sex')"><el-radio-group v-model="form.sex"><el-radio value="0">{{ t('profile.male') }}</el-radio><el-radio value="1">{{ t('profile.female') }}</el-radio><el-radio value="2">{{ t('profile.unspecified') }}</el-radio></el-radio-group></el-form-item><el-button type="primary" native-type="submit" :loading="busy">{{ t('app.save') }}</el-button></el-form></el-tab-pane><el-tab-pane name="password" :label="t('profile.password')"><div class="dialog-form"><PasswordForm /></div></el-tab-pane><el-tab-pane name="wechat" :label="t('profile.wechat')"><WeChatBinding :linked="profile.data?.wxBind === true || profile.data?.wxBind === 'true'" @changed="load" /></el-tab-pane></el-tabs></ResourceState></section></div></div></template>
<style scoped>.profile-grid{display:grid;grid-template-columns:minmax(280px,1fr) minmax(0,2fr);gap:12px}.avatar-area{display:flex;align-items:center;flex-direction:column;gap:16px;margin-bottom:24px}@media(max-width:992px){.profile-grid{grid-template-columns:1fr}}</style>
