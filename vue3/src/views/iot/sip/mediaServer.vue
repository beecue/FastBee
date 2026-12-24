<script setup lang="ts">
import {ref} from 'vue';import {useServices} from '../../../core/services';import {useIotPage,quietHttp,copy,validId} from '../../../core/iot';import {createMediaServerApi} from '../../../api/iot/mediaServer';import {useSipList} from './list-state';
import {text,type Entity} from '../../../types/admin';import Pagination from '../../../components/Pagination.vue';import Editor from './mediaServer-edit.vue';
const s=useServices(),page=useIotPage(s,'iot:video:list'),api=createMediaServerApi(quietHttp(s.http)),query=ref<Entity>({pageNum:1,pageSize:10}),editor=ref<InstanceType<typeof Editor>>();
const {rows,total,load,loaded,state:listState}=useSipList(s,()=>api.listmediaServer({...query.value}));
function edit(row?:Entity,mode:'view'|'edit'|'add'=row?'edit':'add'){if(row&&!rows.value.includes(row))return;editor.value?.openDialog(row,mode);}
async function remove(row:Entity){if(!rows.value.includes(row)||!validId(row.id))return;const id=text(row.id),value=copy(row);if(await page.write('iot:video:remove',()=>api.delmediaServer(id),true,()=>rows.value.includes(row)&&text(row.id)===text(value.id)))await load();}
page.onStart(()=>editor.value?.close());defineExpose({query,rows,total,editor,load,edit,remove});
</script>
<template><div class="page-grid"><div class="page-heading"><div><h1>{{s.t('sipUi.mediaServer')}}</h1><p>{{ s.t('consoleUi.media') }}</p></div><div class="iot-inline"><el-button type="primary" v-if="page.allowed('iot:video:add')" @click="edit()">{{s.t('admin.add')}}</el-button><el-button @click="load">{{s.t('sipUi.refresh')}}</el-button></div></div><el-alert v-if="page.state.error" :title="page.state.error" type="error"/>
<el-alert v-if="listState.error" :title="listState.error" type="error" :closable="false"/>
<div class="iot-cards" :class="{waiting:listState.loading>0}" v-loading="listState.loading>0" :element-loading-text="s.t('app.loading')" :aria-busy="listState.loading>0"><article v-for="row in rows" :key="text(row.id)" class="page-card"><h2>{{row.serverId}}</h2><el-descriptions :column="1"><el-descriptions-item v-for="key in ['ip','protocol','createTime']" :key="key" :label="key==='createTime'?s.t('sipUi.createTime'):key==='ip'?s.t('sipUi.ip'):s.t('iot.field.transport')">{{row[key]}}</el-descriptions-item></el-descriptions><div class="iot-inline"><el-button v-if="page.allowed('iot:video:query')" @click="edit(row,'view')">{{s.t('admin.details')}}</el-button><el-button v-if="page.allowed('iot:video:edit')" @click="edit(row,'edit')">{{s.t('admin.edit')}}</el-button><el-button link type="danger" v-if="page.allowed('iot:video:remove')" @click="remove(row)">{{s.t('admin.remove')}}</el-button></div></article></div><el-empty class="page-card" v-if="loaded&&!listState.loading&&!listState.error&&!total&&!rows.length" :description="s.t('sipUi.empty')"/><Pagination :total="total" :page="Number(query.pageNum)" :limit="Number(query.pageSize)" @update:page="query.pageNum=$event" @update:limit="query.pageSize=$event" @pagination="load"/><Editor ref="editor" @saved="load"/></div></template>
<style scoped>
article { display:flex; flex-direction:column }
article h2 { padding-bottom:10px; border-bottom:1px solid var(--fb-border); color:var(--fb-text) }
article .iot-inline { padding-top:10px; border-top:1px solid var(--fb-border); margin-top:auto }
article :deep(.el-descriptions__label) { color:var(--fb-muted) }
.iot-cards.waiting { min-height: 144px; }
</style>
