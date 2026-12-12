<script setup lang="ts">
import {useServices} from '../../../core/services';
import AppIcon from '../../AppIcon.vue';
const s=useServices();
</script>
<template><a href="https://gitee.com/y_project/RuoYi-Vue" target="_blank" rel="noopener noreferrer" :aria-label="s.t('app.source')" :title="s.t('app.source')"><AppIcon name="github"/></a></template>
