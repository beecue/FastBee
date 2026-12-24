<script setup lang="ts">
import AuthFrame from '../components/AuthFrame.vue';
import PasswordForm from '../components/PasswordForm.vue';
import { useServices } from '../core/services';
const s = useServices(), t = s.t;
</script>
<template>
  <AuthFrame :title="t('auth.changeTitle')">
    <el-alert :title="t('auth.changeRequired')" type="warning" :closable="false" />
    <p>{{ t('auth.changeHelp') }}</p>
    <PasswordForm />
    <el-button link @click="s.logout">{{ t('app.logout') }}</el-button>
  </AuthFrame>
</template>
