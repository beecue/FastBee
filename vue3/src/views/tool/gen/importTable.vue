<script setup lang="ts">
import { computed,ref,watch,onBeforeUnmount } from 'vue';
import { useServices } from '../../../core/services';
import { createToolGenApi } from '../../../api/admin/tool/gen';
import { createAdminList } from '../../../core/admin';
import { text,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
const emit=defineEmits<{ok:[]}>(),s=useServices(),api=createToolGenApi(s.http),visible=ref(false),sources=ref<Entity[]>([]),ready=ref(false),sourceLoading=ref(false),importing=ref(false),loadedSource=ref('');
let sourceTicket=0,requestTicket=0;
const model=createAdminList(s,{title:'admin.importTable',pk:'tableName',permission:'tool:gen',list:async query=>{
  const name=text(query.dataName),ticket=++requestTicket;loadedSource.value='';model.state.selected=[];model.state.rows=[];
  if(!ready.value||!sources.value.some(source=>source.id===name))throw Error(s.t('admin.sourceUnavailable'));
  const result=await api.listDbTable(query);if(visible.value&&ticket===requestTicket&&name===text(model.state.query.dataName))loadedSource.value=name;return result;
},filters:['tableName','tableComment'].map(key=>({key,label:'fields.'+key})),columns:['tableName','tableComment','createTime','updateTime'].map(key=>({key,label:'fields.'+key}))});
const canImport=computed(()=>visible.value&&ready.value&&!sourceLoading.value&&!model.state.loading&&loadedSource.value===text(model.state.query.dataName)&&!!loadedSource.value&&model.state.selected.length>0&&model.state.selected.every(id=>model.state.rows.some(row=>row.tableName===id)));
function chooseSource(value:unknown){const name=text(value);loadedSource.value='';model.state.rows=[];model.state.selected=[];requestTicket++;if(!ready.value||!sources.value.some(source=>source.id===name)){model.state.error=s.t('admin.sourceUnavailable');return;}model.state.query.dataName=name;model.definition.query={dataName:name};model.search();}
async function show(){visible.value=true;const ticket=++sourceTicket;ready.value=false;loadedSource.value='';sources.value=[];sourceLoading.value=true;model.state.selected=[];model.state.rows=[];model.state.error='';try{const result=await api.listDataSource();if(ticket!==sourceTicket||!visible.value)return;sources.value=Array.isArray(result.data)?result.data.map(value=>({id:text(value),label:text(value)})).filter(source=>source.id):[];if(!sources.value.length)throw Error(s.t('admin.sourceUnavailable'));const previous=text(model.state.query.dataName),name=sources.value.some(source=>source.id===previous)?previous:text(sources.value[0]!.id);ready.value=true;model.state.query.dataName=name;model.definition.query={dataName:name};await model.load();}catch(cause){if(ticket===sourceTicket)model.state.error=cause instanceof Error?cause.message:s.t('request.failed');}finally{if(ticket===sourceTicket)sourceLoading.value=false;}}
async function save(){if(!canImport.value||importing.value)return;const name=loadedSource.value,version=requestTicket,tables=model.state.selected.join(',');importing.value=true;try{if(await model.act('import',()=>{if(!canImport.value||name!==loadedSource.value||version!==requestTicket)throw Error(s.t('admin.sourceChanged'));return api.importTable({tables,dataName:name});},true,false)){visible.value=false;emit('ok');}}finally{importing.value=false;}}
function invalidate(){sourceTicket++;requestTicket++;ready.value=false;sourceLoading.value=false;loadedSource.value='';model.state.rows=[];model.state.selected=[];}
watch(visible,open=>{if(!open)invalidate();});onBeforeUnmount(invalidate);
defineExpose({show});
</script>
<template><el-dialog v-model="visible" :title="s.t('admin.importTable')" width="min(1100px,96vw)"><el-select :model-value="text(model.state.query.dataName)" :loading="sourceLoading" :disabled="sourceLoading||importing" @update:model-value="chooseSource"><el-option v-for="source in sources" :key="text(source.id)" :label="text(source.label)" :value="text(source.id)" /></el-select><AdminGrid :model="model" manual-load /><template #footer><el-button @click="visible=false">{{s.t('app.cancel')}}</el-button><el-button type="primary" :loading="importing" :disabled="!canImport||importing" @click="save">{{s.t('admin.import')}}</el-button></template></el-dialog></template>
