<script setup lang="ts">
import { computed } from 'vue';
import zh from 'element-plus/es/locale/lang/zh-cn';
import en from 'element-plus/es/locale/lang/en';
import { useServices } from './core/services';
const s = useServices(), locale = computed(() => s.preferences.language === 'en-US' ? en : zh);
</script>
<template><el-config-provider :locale="locale" :size="s.preferences.size"><RouterView /></el-config-provider></template>
