<script setup lang="ts">
import {useServices} from '../../../core/services';
import {copyBrowserText} from '../../../core/iot-sdk';
import IconSelect from '../../../components/IconSelect/index.vue';
const s=useServices();
async function copy(name:string){try{await copyBrowserText('<AppIcon name="'+name+'" />');s.ui.success(s.t('admin.copied'));}catch{s.ui.error(s.t('request.failed'));}}
</script>
<template><section class="page-card"><h1>{{s.t('fields.icon')}}</h1><p>{{s.t('app.copyIcon')}}</p><IconSelect @selected="copy"/></section></template>
