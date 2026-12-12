<script setup lang="ts">
import {useServices} from '../../../core/services';
import AppIcon from '../../AppIcon.vue';
const s=useServices();
</script>
<template><a href="http://doc.ruoyi.vip/ruoyi-vue" target="_blank" rel="noopener noreferrer" :aria-label="s.t('app.documentation')" :title="s.t('app.documentation')"><AppIcon name="question"/></a></template>
