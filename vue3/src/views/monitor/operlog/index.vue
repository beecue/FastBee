<script setup lang="ts">
import { ref,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createMonitorOperlogApi } from '../../../api/admin/monitor/operlog';
import { text,entity,identifier,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createMonitorOperlogApi(s.http);
const model=createAdminList(s,{title:'admin.operlog',pk:'operId',permission:'monitor:operlog',list:api.list,remove:api.delOperlog, exportUrl:'/monitor/operlog/export',dates:true,localPage:false,filters:[{"key":"operIp","label":"fields.operIp","kind":"text"},{"key":"title","label":"fields.title","kind":"text"},{"key":"operName","label":"fields.operName","kind":"text"},{"key":"businessType","label":"fields.businessType","kind":"select","dict":"sys_oper_type"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_common_status"}],columns:[{"key":"operId","label":"fields.operId","sortable":false},{"key":"title","label":"fields.title","sortable":false},{"key":"businessType","label":"fields.businessType","sortable":false,"dict":"sys_oper_type"},{"key":"operName","label":"fields.operName","sortable":true},{"key":"operIp","label":"fields.operIp","sortable":false},{"key":"operLocation","label":"fields.operLocation","sortable":false},{"key":"status","label":"fields.status","sortable":false,"dict":"sys_common_status"},{"key":"operTime","label":"fields.operTime","sortable":true},{"key":"costTime","label":"fields.costTime","sortable":true}]});

const detail=ref<Entity>({}),detailOpen=ref(false);function show(row:Entity){if(!model.permitted('query'))return;detail.value=row;detailOpen.value=true;}
</script>
<template><AdminGrid :model="model"><template #toolbar><el-button v-if="model.permitted('remove')" type="danger" plain @click="model.act('remove',()=>api.cleanOperlog(),true)">{{s.t('admin.clean')}}</el-button></template><template #actions="{row}"><el-button v-if="model.permitted('query')" link @click="show(row)">{{s.t('admin.detail')}}</el-button></template><el-dialog v-model="detailOpen" :title="s.t('admin.detail')" width="min(900px,96vw)"><el-descriptions :column="1" border><el-descriptions-item v-for="key in ['title','businessType','operName','operIp','operLocation','operUrl','requestMethod','method','operParam','jsonResult','status','costTime','operTime','errorMsg']" :key="key" :label="s.t('fields.'+key)"><pre>{{text(detail[key])}}</pre></el-descriptions-item></el-descriptions></el-dialog></AdminGrid></template>
<style scoped>pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:0}</style>
