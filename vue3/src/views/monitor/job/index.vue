<script setup lang="ts">
import { ref } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createMonitorJobApi } from '../../../api/admin/monitor/job';
import { identifier,entity,text,type Entity,type Field } from '../../../types/admin';
import { errorText } from '../../../types';
import { validateQuartz } from '../../../core/quartz';
import AdminGrid from '../../../components/AdminGrid.vue';
import CronEditor from '../../../components/CronEditor.vue';
const s=useServices(),api=createMonitorJobApi(s.http),detail=ref<Entity>({}),detailOpen=ref(false);
const f=(key:string,extra:Partial<Field>={}):Field=>({key,label:'fields.'+key,...extra});
const model=createAdminList(s,{title:'admin.job',pk:'jobId',permission:'monitor:job',list:api.listJob,fetch:api.getJob,add:api.addJob,update:api.updateJob,remove:api.delJob,exportUrl:'/monitor/job/export',defaults:{misfirePolicy:'1',concurrent:'1',status:'1'},filters:[f('jobName'),f('jobGroup',{kind:'select',dict:'sys_job_group'}),f('status',{kind:'select',dict:'sys_job_status'})],columns:['jobId','jobName','jobGroup','invokeTarget','cronExpression','status'].map(key=>({key,label:'fields.'+key,dict:key==='jobGroup'?'sys_job_group':key==='status'?'sys_job_status':undefined})),fields:[f('jobName',{required:true}),f('jobGroup',{kind:'select',dict:'sys_job_group',required:true}),f('invokeTarget',{required:true}),f('cronExpression',{required:true,validate:value=>validateQuartz(text(value))}),f('misfirePolicy',{kind:'select',choices:['0','1','2','3'].map(value=>({value,label:'',labelKey:'admin.misfire'+value}))}),f('concurrent',{kind:'select',choices:[{value:'0',label:'',labelKey:'admin.allow'},{value:'1',label:'',labelKey:'admin.forbid'}]}),f('status',{kind:'select',dict:'sys_job_status'})]});
async function show(row:Entity){if(!model.permitted('query'))return;try{detail.value=entity((await api.getJob(identifier(row.jobId))).data);detailOpen.value=true;}catch(error){s.ui.error(errorText(error));}}
async function run(row:Entity){await model.act('changeStatus',()=>api.runJob(identifier(row.jobId),text(row.jobGroup)),true);}
async function status(row:Entity){await model.act('changeStatus',()=>api.changeJobStatus(identifier(row.jobId),String(row.status)==='0'?'1':'0'),true);}
</script>
<template><AdminGrid :model="model"><template #form="{form}"><CronEditor :model-value="text(form.cronExpression)" @update:model-value="form.cronExpression=$event" /></template><template #actions="{row}"><el-button v-if="model.permitted('query')" link @click="show(row)">{{s.t('admin.detail')}}</el-button><el-button v-if="model.permitted('changeStatus')" link @click="run(row)">{{s.t('admin.runOnce')}}</el-button><el-button v-if="model.permitted('query')" link @click="s.router.push('/monitor/job-log/index/'+row.jobId)">{{s.t('admin.jobLog')}}</el-button></template><template #column-status="{row}"><el-button :disabled="!model.permitted('changeStatus')" link @click="status(row)">{{s.t(String(row.status)==='0'?'admin.enabled':'admin.disabled')}}</el-button></template></AdminGrid><el-dialog v-model="detailOpen" :title="s.t('admin.detail')" width="min(900px,95vw)"><el-descriptions :column="1" border><el-descriptions-item v-for="key in ['jobId','jobName','jobGroup','createTime','cronExpression','nextValidTime','invokeTarget','status','concurrent','misfirePolicy']" :key="key" :label="s.t('fields.'+key)">{{text(detail[key])}}</el-descriptions-item></el-descriptions></el-dialog></template>
