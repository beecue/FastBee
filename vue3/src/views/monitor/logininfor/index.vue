<script setup lang="ts">
import { ref,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createMonitorLogininforApi } from '../../../api/admin/monitor/logininfor';
import { text,entity,identifier,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createMonitorLogininforApi(s.http);
const model=createAdminList(s,{title:'admin.logininfor',pk:'infoId',permission:'monitor:logininfor',list:api.list,remove:api.delLogininfor, exportUrl:'/monitor/logininfor/export',dates:true,localPage:false,filters:[{"key":"ipaddr","label":"fields.ipaddr","kind":"text"},{"key":"userName","label":"fields.userName","kind":"text"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_common_status"}],columns:[{"key":"infoId","label":"fields.infoId","sortable":false},{"key":"userName","label":"fields.userName","sortable":false},{"key":"ipaddr","label":"fields.ipaddr","sortable":false},{"key":"loginLocation","label":"fields.loginLocation","sortable":false},{"key":"browser","label":"fields.browser","sortable":false},{"key":"os","label":"fields.os","sortable":false},{"key":"status","label":"fields.status","sortable":false,"dict":"sys_common_status"},{"key":"msg","label":"fields.msg","sortable":false},{"key":"loginTime","label":"fields.loginTime","sortable":true}]});

async function unlock(){const row=model.state.rows.find(row=>row.infoId===model.state.selected[0]);if(row)await model.act('unlock',()=>api.unlockLogininfor(text(row.userName)),true);}
</script>
<template><AdminGrid :model="model"><template #toolbar><el-button v-if="model.permitted('unlock')" :disabled="model.state.selected.length!==1" @click="unlock">{{s.t('admin.unlock')}}</el-button><el-button v-if="model.permitted('remove')" type="danger" plain @click="model.act('remove',()=>api.cleanLogininfor(),true)">{{s.t('admin.clean')}}</el-button></template></AdminGrid></template>
<style scoped>pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:0}</style>
