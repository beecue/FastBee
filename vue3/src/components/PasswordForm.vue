<script setup lang="ts">
import { reactive, ref } from 'vue';
import { useServices } from '../core/services';
import { errorText } from '../types';
const s = useServices(), t = s.t, form = reactive({ oldPassword: '', newPassword: '', confirmation: '' }), busy = ref(false), error = ref('');
async function submit() { busy.value = true; error.value = ''; try { await s.changePassword(form.oldPassword, form.newPassword, form.confirmation); } catch (cause) { error.value = errorText(cause); } finally { busy.value = false; } }
</script>
<template><el-alert v-if="error" :title="error" type="error" :closable="false" role="alert" /><el-form label-position="top" @submit.prevent="submit">
<el-form-item :label="t('auth.oldPassword')" required><el-input v-model="form.oldPassword" type="password" show-password autocomplete="current-password" /></el-form-item>
<el-form-item :label="t('auth.newPassword')" required><el-input v-model="form.newPassword" type="password" show-password autocomplete="new-password" /></el-form-item>
<el-form-item :label="t('auth.confirmPassword')" required><el-input v-model="form.confirmation" type="password" show-password autocomplete="new-password" /></el-form-item>
<el-button native-type="submit" type="primary" :loading="busy">{{ t('auth.changeAction') }}</el-button></el-form></template>
