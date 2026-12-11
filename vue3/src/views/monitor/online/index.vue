<script setup lang="ts">
import { ref,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createMonitorOnlineApi } from '../../../api/admin/monitor/online';
import { text,entity,identifier,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createMonitorOnlineApi(s.http);
const model=createAdminList(s,{title:'admin.online',pk:'tokenId',permission:'monitor:online',list:api.list, dates:false,localPage:true,filters:[{"key":"ipaddr","label":"fields.ipaddr","kind":"text"},{"key":"userName","label":"fields.userName","kind":"text"}],columns:[{"key":"tokenId","label":"fields.tokenId"},{"key":"userName","label":"fields.userName"},{"key":"ipaddr","label":"fields.ipaddr"},{"key":"loginLocation","label":"fields.loginLocation"},{"key":"browser","label":"fields.browser"},{"key":"os","label":"fields.os"},{"key":"loginTime","label":"fields.loginTime"}]});

</script>
<template><AdminGrid :model="model"><template #actions="{row}"><el-button v-if="model.permitted('forceLogout')" link type="danger" @click="model.act('forceLogout',()=>api.forceLogout(text(row.tokenId)),true)">{{s.t('admin.forceLogout')}}</el-button></template></AdminGrid></template>
<style scoped>pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:0}</style>
