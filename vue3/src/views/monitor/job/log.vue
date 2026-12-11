<script setup lang="ts">
import { ref,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createMonitorJobLogApi } from '../../../api/admin/monitor/jobLog';
import { text,entity,identifier,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
import { useRoute } from 'vue-router';
import { createMonitorJobApi } from '../../../api/admin/monitor/job';
const s=useServices(),api=createMonitorJobLogApi(s.http);
const model=createAdminList(s,{title:'admin.jobLog',pk:'jobLogId',permission:'monitor:job',list:api.listJobLog,remove:api.delJobLog, exportUrl:'/monitor/jobLog/export',dates:true,localPage:false,filters:[{"key":"jobName","label":"fields.jobName","kind":"text"},{"key":"jobGroup","label":"fields.jobGroup","kind":"select","dict":"sys_job_group"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_common_status"}],columns:[{"key":"jobLogId","label":"fields.jobLogId"},{"key":"jobName","label":"fields.jobName"},{"key":"jobGroup","label":"fields.jobGroup","dict":"sys_job_group"},{"key":"invokeTarget","label":"fields.invokeTarget"},{"key":"jobMessage","label":"fields.jobMessage"},{"key":"status","label":"fields.status","dict":"sys_common_status"},{"key":"createTime","label":"fields.createTime"}]});

const detail=ref<Entity>({}),detailOpen=ref(false);function show(row:Entity){if(!model.permitted('query'))return;detail.value=row;detailOpen.value=true;}
const route=useRoute();onMounted(async()=>{if(route.params.jobId){try{const job=await createMonitorJobApi(s.http).getJob(identifier(route.params.jobId));model.state.query.jobName=entity(job.data).jobName;model.state.query.jobGroup=entity(job.data).jobGroup;}catch{/* 用户仍可使用日志查询条件。 */}}model.search();});
</script>
<template><AdminGrid :model="model" manual-load><template #toolbar><el-button v-if="model.permitted('remove')" type="danger" plain @click="model.act('remove',()=>api.cleanJobLog(),true)">{{s.t('admin.clean')}}</el-button></template><template #actions="{row}"><el-button v-if="model.permitted('query')" link @click="show(row)">{{s.t('admin.detail')}}</el-button></template><el-dialog v-model="detailOpen" :title="s.t('admin.detail')" width="min(900px,96vw)"><el-descriptions :column="1" border><el-descriptions-item v-for="key in ['jobLogId','jobName','jobGroup','createTime','invokeTarget','jobMessage','status','exceptionInfo']" :key="key" :label="s.t('fields.'+key)"><pre>{{text(detail[key])}}</pre></el-descriptions-item></el-descriptions></el-dialog></AdminGrid></template>
<style scoped>pre{white-space:pre-wrap;overflow-wrap:anywhere;margin:0}</style>
