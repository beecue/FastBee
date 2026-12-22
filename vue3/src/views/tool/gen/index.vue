<script setup lang="ts">
import { hasAnyRole } from '../../../utils/security';
import { computed, ref } from 'vue';
import { previewTokens } from './preview';
import { useServices } from '../../../core/services';
import { createAdminList } from '../../../core/admin';
import { createToolGenApi } from '../../../api/admin/tool/gen';
import { identifier,entity,text,type Entity } from '../../../types/admin';
import AdminGrid from '../../../components/AdminGrid.vue';
import ImportTable from './importTable.vue';
const s=useServices(),api=createToolGenApi(s.http),picker=ref<InstanceType<typeof ImportTable>>(),previewOpen=ref(false),preview=ref<Entity>({}),active=ref('');
const model=createAdminList(s,{title:'admin.generator',pk:'tableId',permission:'tool:gen',list:api.listTable,remove:api.delTable,dates:true,filters:['tableName','tableComment'].map(key=>({key,label:'fields.'+key})),columns:['tableId','tableName','tableComment','className','createTime','updateTime'].map(key=>({key,label:'fields.'+key}))});
const tokens = computed(() => previewTokens(text(preview.value[active.value])));
async function show(row:Entity){await model.act('preview',async()=>{preview.value=entity((await api.previewTable(identifier(row.tableId))).data);active.value=Object.keys(preview.value)[0]??'';previewOpen.value=true;},false,false);}
async function generate(row?:Entity){const selected=row?[row]:model.state.rows.filter(item=>model.state.selected.includes(identifier(item.tableId)));if(!selected.length)return;await model.act('code',async()=>{if(row&&String(row.genType)==='1'){await api.genCode(text(row.tableName));return;}const blob=await s.http.request<Blob>({url:'/tool/gen/batchGenCode',method:'GET',params:{tables:selected.map(item=>item.tableName).join(',')},responseType:'blob'});if(!blob.size)throw Error(s.t('request.invalidDownload'));await s.ui.save(blob,'fastbee.zip');},true,false);}
async function copy(){try{await navigator.clipboard.writeText(text(preview.value[active.value]));s.ui.success(s.t('admin.copied'));}catch{s.ui.warning(s.t('request.failed'));}}
</script>
<template><AdminGrid :model="model"><template #toolbar><el-button v-if="hasAnyRole(s.user.roles,['admin'])" disabled>{{s.t('admin.createTable')}}</el-button><el-button v-if="model.permitted('import')" @click="picker?.show()">{{s.t('admin.importTable')}}</el-button><el-button v-if="model.permitted('code')" :disabled="!model.state.selected.length" @click="generate()">{{s.t('admin.generate')}}</el-button><el-button v-if="model.permitted('edit')" :disabled="model.state.selected.length!==1" @click="s.router.push('/tool/gen-edit/index/'+model.state.selected[0])">{{s.t('admin.edit')}}</el-button></template><template #actions="{row}"><el-button v-if="model.permitted('preview')" link @click="show(row)">{{s.t('app.preview')}}</el-button><el-button v-if="model.permitted('edit')" link @click="s.router.push('/tool/gen-edit/index/'+row.tableId)">{{s.t('admin.edit')}}</el-button><el-button v-if="model.permitted('edit')" link @click="model.act('edit',()=>api.synchDb(text(row.tableName)),true)">{{s.t('admin.synchronize')}}</el-button><el-button v-if="model.permitted('code')" link @click="generate(row)">{{s.t('admin.generate')}}</el-button></template><p v-if="hasAnyRole(s.user.roles,['admin'])" class="page-card">{{s.t('admin.createTableGuide')}}</p></AdminGrid><ImportTable ref="picker" @ok="model.load" /><el-dialog v-model="previewOpen" :title="s.t('app.preview')" width="min(1200px,96vw)"><el-button @click="copy">{{s.t('admin.copy')}}</el-button><el-tabs v-model="active"><el-tab-pane v-for="name in Object.keys(preview)" :key="String(name)" :name="String(name)" :label="String(name).split('/').at(-1)"><pre v-if="String(name) === active" class="generator-preview"><code><span v-for="(token,i) in tokens" :key="i" :class="token.kind">{{ token.value }}</span></code></pre></el-tab-pane></el-tabs></el-dialog></template>
<style scoped>pre{white-space:pre-wrap;overflow-wrap:anywhere;font-family:var(--el-font-family-monospace,monospace);max-height:65vh;overflow:auto}
pre{padding:16px;background:var(--el-fill-color-lighter);color:var(--el-text-color-primary);border-radius:6px}
.keyword{font-weight:600;color:#7040ad}.comment{color:#58636d;font-style:italic}.number{color:#a2420a}.literal{color:#136543}
:global(html.dark .el-dialog .generator-preview .keyword){color:#d5acff}:global(html.dark .el-dialog .generator-preview .comment){color:#abb6c1}:global(html.dark .el-dialog .generator-preview .number){color:#ffb77d}:global(html.dark .el-dialog .generator-preview .literal){color:#88dcb5}
</style>
