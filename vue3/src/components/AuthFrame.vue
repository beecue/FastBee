<script setup lang="ts">
import LanguageSwitch from './LanguageSwitch.vue';
import logo from '../assets/logo.gif';
import { useServices } from '../core/services';
defineProps<{ title: string }>();
const s = useServices();
</script>
<template><main class="auth-page"><header class="auth-header"><a href="https://fastbee.cn" target="_blank" rel="noopener noreferrer"><img :src="logo" :alt="s.t('app.name')" /></a><LanguageSwitch /></header>
<section class="auth-panel"><h1>{{ title }}</h1><slot /></section><footer>{{ s.t('app.copyright') }}</footer></main></template>
