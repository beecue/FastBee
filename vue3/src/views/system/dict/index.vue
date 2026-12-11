<script setup lang="ts">
import { reactive,watch,onMounted } from 'vue';
import { useServices } from '../../../core/services';
import { createAdminList,treeRows,treeChoices } from '../../../core/admin';
import { createSystemDictTypeApi } from '../../../api/admin/system/dict/type';
import { entity,entities,identifier,type Entity } from '../../../types/admin';
import { errorText } from '../../../types';
import AdminGrid from '../../../components/AdminGrid.vue';
const s=useServices(),api=createSystemDictTypeApi(s.http);
let originalType='';
async function writeType(data:Entity,update=false){const result=await(update?api.updateType(data):api.addType(data));s.invalidateDictionary(...[String(data.dictType),...(update?[originalType]:[])]);return result;}
async function removeTypes(ids:string){const selected=new Set(ids.split(',')),affected=model.state.rows.filter(row=>selected.has(String(row.dictId))).map(row=>String(row.dictType));const result=await api.delType(ids);s.invalidateDictionary(...affected);return result;}
async function refresh(){const result=await api.refreshCache();s.invalidateDictionary();return result;}
const model=createAdminList(s,{"title":"admin.dict","pk":"dictId","permission":"system:dict","filters":[{"key":"dictName","label":"fields.dictName"},{"key":"dictType","label":"fields.dictType"},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"}],"fields":[{"key":"dictName","label":"fields.dictName","required":true,"max":100},{"key":"dictType","label":"fields.dictType","required":true,"max":100,"validate":value=>/^[a-z][a-z0-9_]*$/.test(String(value))},{"key":"status","label":"fields.status","kind":"select","dict":"sys_normal_disable"},{"key":"remark","label":"fields.remark","kind":"textarea"}],"defaults":{"status":"0"},"columns":[{"key":"dictId","label":"fields.dictId"},{"key":"dictName","label":"fields.dictName"},{"key":"dictType","label":"fields.dictType"},{"key":"status","label":"fields.status","dict":"sys_normal_disable"},{"key":"remark","label":"fields.remark"},{"key":"createTime","label":"fields.createTime"}],"dates":true,"exportUrl":"/system/dict/type/export", list:api.listType,fetch:id=>api.getType(id),add:data=>writeType(data),update:data=>writeType(data,true),remove:removeTypes,initialize(_result,form){originalType=String(form.dictType??'');}});

</script>
<template><AdminGrid :model="model"><template #toolbar><el-button v-if="model.permitted('remove')" @click="model.act('remove',()=>refresh(),true)">{{s.t('admin.refreshCache')}}</el-button></template><template #actions="{row}"><el-button link type="primary" @click="s.router.push('/system/dict-data/index/'+row.dictId)">{{s.t('admin.dictData')}}</el-button></template></AdminGrid></template>
